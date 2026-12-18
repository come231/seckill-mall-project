"""5 个工具(提示词合同中的 Skill)。

**文案逐字移植**自 Java 版 `tool/` 包:订单状态映射、`共查到…单`、`- <名称> | 售价 ¥…`、
各类兜底话术都必须一模一样 —— 前端的转人工横幅、评测断言、以及答辩演示都依赖这些字符串。

**身份不是工具参数**:userId / sessionId 来自请求上下文(:data:`CTX` 这个 ContextVar),
模型无法选择查谁的订单。工具名 = 方法名,与 `skills/*.md` 的文件名一一对应。

**工具描述取自 `skills/<工具名>.md` 的 front-matter**:Java 版用
`ExternalDescriptionToolCallback` 把 `@Tool(description=…)` 的文案外置到 md,免改代码即可调优。
这里沿用同一份 md(经 `prompts.skill_docs()`),md 缺失时才回落到 Java 注解里的原文。
"""

from __future__ import annotations

import logging
from contextvars import ContextVar
from dataclasses import dataclass
from decimal import Decimal
from typing import Any

from langchain_core.tools import StructuredTool
from pydantic import BaseModel, Field

from app import prompts, rpc, session

log = logging.getLogger(__name__)

# 服务端上限(与 Java 版一致)
LIST_LIMIT_MIN, LIST_LIMIT_MAX = 1, 20
RECOMMEND_LIMIT_MIN, RECOMMEND_LIMIT_MAX = 1, 10
DEFAULT_LIST_LIMIT = 10
DEFAULT_RECOMMEND_LIMIT = 5
PREFERENCE_ORDER_LIMIT = 5

STOCK_PLENTY_THRESHOLD = 1000
STOCK_UNKNOWN = "暂不可用"

NEED_LOGIN = (
    "当前未识别到登录用户,无法查询订单。请提示用户先在商城登录(登录后若仍查不到,刷新页面即可),"
    "不要向用户索要订单号。"
)

ORDER_DOWN = "订单服务暂时不可用,请稍后再试,或让我为您转人工客服。"
PRODUCT_DOWN = "商品服务暂时不可用,请稍后再试,或让我为您转人工客服。"
ORDER_ABNORMAL = "订单服务返回异常,请稍后再试,或让我为您转人工客服。"


# ---------------------------------------------------------------- 请求上下文

@dataclass(frozen=True)
class RequestCtx:
    user_id: int | None = None
    session_id: str | None = None


CTX: ContextVar[RequestCtx] = ContextVar("robot_request_ctx", default=RequestCtx())


def use_context(user_id: int | None, session_id: str | None):
    """在请求入口设置身份。返回的 token 供 finally 里 :func:`reset_context` 还原。"""
    return CTX.set(RequestCtx(user_id=user_id, session_id=session_id))


def reset_context(token) -> None:
    CTX.reset(token)


def _user_id() -> int | None:
    return CTX.get().user_id


def _session_id() -> str | None:
    return CTX.get().session_id


# ---------------------------------------------------------------- 格式化

def order_status_text(s: int) -> str:
    """订单状态编码说明:见 mall-seckill order.STATUS(-1 创建中 0 待支付 1 已支付 2 取消 3 完成)。"""
    return {
        -1: "订单创建中(待确认)",
        0: "待支付(请尽快完成付款)",
        1: "已支付(仓库备货/发货处理中)",
        2: "已取消",
        3: "已完成(交易成功,货物通常已送达/可确认收货)",
    }.get(s, f"未知状态({s})")


def _amount(v: Any) -> str:
    """按 BigDecimal.toPlainString 的口径输出金额:不用科学计数法,不额外补零。"""
    if v is None:
        return "0"
    if isinstance(v, bool):
        return str(int(v))
    if isinstance(v, int):
        return str(v)
    if isinstance(v, Decimal):
        return format(v, "f")
    if isinstance(v, float):
        return str(int(v)) if v.is_integer() else format(Decimal(str(v)), "f")
    s = str(v)
    try:
        return format(Decimal(s), "f")
    except Exception:  # noqa: BLE001 —— 非数字就原样输出,不让格式化把回答变成报错
        return s


def _txt(v: Any) -> str:
    return "" if v is None else str(v)


def _num(v: Any) -> int | None:
    if v is None or isinstance(v, bool):
        return None
    if isinstance(v, int):
        return v
    try:
        return int(float(v))
    except (TypeError, ValueError):
        return None


def _blank_to_none(s: Any) -> str | None:
    if s is None:
        return None
    t = str(s).strip()
    return t or None


def _is_seckill(p: dict) -> bool:
    sp = p.get("seckillPrice")
    if sp is None:
        return False
    try:
        return Decimal(str(sp)).signum() > 0
    except Exception:  # noqa: BLE001
        return False


def state_of(available: int | None) -> str:
    """库存量 → 三档状态。None/<=0 视为缺货。"""
    if available is None or available <= 0:
        return "缺货"
    return "充足" if available > STOCK_PLENTY_THRESHOLD else "预警"


def stock_state(p: dict) -> str:
    """取该商品的库存状态(三档)。

    秒杀商品看秒杀配额,普通商品看总库存 —— 用户下单走哪条链路,就看哪个口径的可购性;
    两者都取不到时如实回「暂不可用」,**绝不拿销量顶上**。
    """
    pid = _num(p.get("id"))
    if pid is None:
        return STOCK_UNKNOWN
    try:
        stock = rpc.get_stock(pid)
        if stock is None:
            return STOCK_UNKNOWN
        available = stock.get("seckillStock") if _is_seckill(p) else stock.get("stockNum")
    except Exception as e:  # noqa: BLE001
        log.warning("[tool] 库存服务调用失败 productId=%s : %s", pid, e)
        return STOCK_UNKNOWN
    return state_of(_num(available))


# ---------------------------------------------------------------- 订单工具

def _filter_desc(keyword: str | None, date_from: str | None, date_to: str | None,
                 status: int | None) -> str:
    """把筛选条件描述成人话,便于模型在回答里交代「查的是什么范围」。"""
    d = []
    if keyword is not None:
        d.append(f"含「{keyword}」")
    if date_from is not None or date_to is not None:
        d.append(f"下单时间 {date_from if date_from is not None else '不限'} 至 "
                 f"{date_to if date_to is not None else '不限'}")
    if status is not None:
        d.append(f"状态为「{order_status_text(status)}」")
    return "、".join(d)


def _append_items(sb: list[str], order: dict) -> None:
    items = order.get("items")
    if not items:
        sb.append("    (无明细)\n")
        return
    for it in items:
        sp = it.get("seckillPrice")
        unit = sp if (_num(sp) or 0) > 0 else it.get("productPrice")
        line = f"    {_txt(it.get('productName'))} × {_num(it.get('buyNum')) or 0}"
        if unit is not None:
            line += f"(单价 ¥{_amount(unit)})"
        sb.append(line + "\n")


def _append_order(sb: list[str], order: dict) -> None:
    """单条订单的一行摘要 + 明细(免订单号列表与按订单号查询共用同一套口径)。"""
    st = _num(order.get("status"))
    st = 0 if st is None else st
    ct = order.get("createTime")
    sb.append(
        f"- {_txt(order.get('orderNo'))}"
        f" | {order_status_text(st)}"
        f" | 下单 {_txt(ct) if ct else '未知'}"
        f" | 金额 ¥{_amount(order.get('totalAmount'))}\n"
    )
    _append_items(sb, order)


def _recent_product_names(user_id: int) -> str | None:
    """该账户最近买过的商品名(去重、最多 8 个),用于关键词零命中时让模型反问确认。

    刻意不带任何筛选条件:目的是告诉模型「这个账户到底买过什么」。
    任何异常都吞掉返回 None —— 这只是补救提示,不能因为它把主回答变成报错。
    """
    try:
        data = rpc.search_user_orders(user_id, None, None, None, None, PREFERENCE_ORDER_LIMIT)
        if not data or not data.get("orders"):
            return None
        names: dict[str, None] = {}
        for o in data["orders"]:
            for it in (o.get("items") or []):
                name = _blank_to_none(it.get("productName"))
                if name:
                    names[name] = None
                if len(names) >= 8:
                    break
            if len(names) >= 8:
                break
        return "、".join(names) if names else None
    except Exception as e:  # noqa: BLE001
        log.debug("[tool] 取近期商品名失败(忽略) userId=%s : %s", user_id, e)
        return None


def query_my_orders(productKeyword: str | None = None, dateFrom: str | None = None,
                    dateTo: str | None = None, status: int | None = None,
                    limit: int | None = None) -> str:
    user_id = _user_id()
    if user_id is None:
        return NEED_LOGIN
    keyword = _blank_to_none(productKeyword)
    date_from = _blank_to_none(dateFrom)
    date_to = _blank_to_none(dateTo)
    size = DEFAULT_LIST_LIMIT if (limit is None or limit < LIST_LIMIT_MIN) else min(limit, LIST_LIMIT_MAX)
    try:
        data = rpc.search_user_orders(user_id, keyword, date_from, date_to, status, size)
        if data is None:
            log.warning("[tool] 订单列表返回异常 userId=%s data=null", user_id)
            return ORDER_ABNORMAL

        orders = data.get("orders") or []
        total = _num(data.get("total")) or 0
        desc = _filter_desc(keyword, date_from, date_to, status)

        if not orders:
            miss = [f"没有查到{desc}的订单。"]
            if keyword is not None:
                # 关键词是按 order_item.product_name 快照模糊匹配的,而库里存的是「Apple iPhone 16」
                # 这种型号名,用户说的却是品类词(「我买的那台手机」)。全库无品类词 → 直接回
                # 「您没买过」是错的,而且模型据此编不出正确答案。这里把该账户最近真买过的商品名
                # 回给模型,让它反问一句就能补救。
                hint = _recent_product_names(user_id)
                if hint:
                    miss.append(
                        f"⚠️ 但该账户近期确实有订单,买过的商品是:{hint}。"
                        "用户说的品类词可能没出现在商品名里(如库里叫「Apple iPhone 16」而用户说「手机」)。"
                        "请用这些真实商品名向用户确认是哪一笔,确认后再用 queryMyOrders 传具体商品名重查,"
                        "或直接按时间/状态查;不要因此告诉用户「没买过」。"
                    )
                    return "".join(miss)
            miss.append("请如实告知用户;若用户坚持有,提示订单号可能属于其它账号,或建议转人工核实。不要凭空编造订单。")
            return "".join(miss)

        sb = [f"共查到{desc}的订单 {total} 单"]
        if total > len(orders):
            sb.append(f"(下面只列出最近的 {len(orders)} 单)")
        sb.append("。\n")
        sb.append(f"其中未取消订单的金额合计:¥{_amount(data.get('totalAmount'))}\n")
        for o in orders:
            _append_order(sb, o)
        if keyword is not None:
            sb.append("说明:按商品名筛选是按订单里是否含该商品,命中的订单会连同一单里的其它商品一起列出,"
                      "所以「N 单」不等于「买过 N 次」。\n")
        sb.append("回答时请列出订单号,方便用户后续指代或截图;不要在状态之外脑补物流轨迹。")

        # A1: 记住最近一单,后续「上面那单/它」免重复报号
        sid = _session_id()
        first_no = orders[0].get("orderNo")
        if sid and first_no:
            session.remember(sid, "lastOrderNo", str(first_no))
        return "".join(sb)
    except Exception as e:  # noqa: BLE001
        log.error("[tool] 订单列表调用失败 userId=%s : %s", user_id, e)
        return ORDER_DOWN


def query_order_by_order_no(orderNo: str | None = None) -> str:
    no = _blank_to_none(orderNo)
    if no is None:
        return "请提供订单号,我再帮您查询。"
    # 带上当前登录用户:服务端会校验归属,避免用别人的订单号查到明细
    user_id = _user_id()
    try:
        o = rpc.detail_by_order_no(no, user_id)
        if o is None:
            log.info("[tool] 订单未找到或归属不符: orderNo=%s userId=%s", no, user_id)
            if user_id is None:
                return (f"没有查询到订单号为 {no} 的订单。当前未识别到登录用户,请提示用户先登录后再查;"
                        "不要在未登录状态下透露任何订单信息。")
            return (f"没有查询到订单号为 {no} 的订单(也可能该订单不属于当前登录账号)。"
                    "请用户核对订单号,若确实是本人订单可让我转人工核实。")

        st = _num(o.get("status"))
        st = 0 if st is None else st
        sb = [f"订单 {_txt(o.get('orderNo'))} 当前状态:{order_status_text(st)}\n"]
        sb.append(f"下单时间:{_txt(o.get('createTime'))}\n")
        pay_time = o.get("payTime")
        if pay_time is not None and str(pay_time).strip():
            sb.append(f"支付时间:{pay_time}\n")
        if o.get("totalAmount") is not None:
            sb.append(f"订单金额:¥{_amount(o.get('totalAmount'))}\n")
        sb.append("商品明细:\n")
        _append_items(sb, o)

        # A1: 命中真实订单 → 记住 orderNo,后续指代免重复报号
        sid = _session_id()
        if sid:
            session.remember(sid, "lastOrderNo", no)
        return "".join(sb)
    except Exception as e:  # noqa: BLE001
        log.error("[tool] 订单微服务调用失败 orderNo=%s : %s", no, e)
        return ORDER_DOWN


# ---------------------------------------------------------------- 商品工具

def query_product_by_name(productName: str | None = None) -> str:
    kw = _blank_to_none(productName)
    if kw is None:
        return "请提供商品名称,我再帮您查询。"
    try:
        rows = rpc.search_products(kw)
        if not rows:
            return f"未找到名为「{kw}」的在售商品,请让用户确认名称或给出更完整的关键词。"

        sb = ["找到的在售商品:\n"]
        first = rows[0]
        for p in rows:
            line = f"- {_txt(p.get('productName'))} | 售价 ¥{_amount(p.get('price'))}"
            if _is_seckill(p):
                line += f" | 秒杀价 ¥{_amount(p.get('seckillPrice'))}"
            # num 是销量(前端「已售」),必须标成已售,不能当库存
            if p.get("num") is not None:
                line += f" | 已售 {_num(p.get('num'))} 件"
            line += f" | 库存状态:{stock_state(p)}"
            sb.append(line + "\n")
        sb.append("说明:库存状态只有 充足/预警/缺货 三档,没有具体数字;「已售 N 件」是历史销量,不是库存。")

        # A1: 命中真实商品 → 记住商品名,后续"它/这款"免重复输入
        sid = _session_id()
        if sid and first.get("productName"):
            session.remember(sid, "lastProductName", str(first["productName"]))
        return "".join(sb)
    except Exception as e:  # noqa: BLE001
        log.error("[tool] 商品微服务调用失败 keyword=%s : %s", kw, e)
        return PRODUCT_DOWN


def _recent_purchase_hint() -> str | None:
    """取该用户最近买过的商品名,拼成一行偏好线索;未登录/无订单/服务异常时返回 None(不阻断推荐)。"""
    user_id = _user_id()
    if user_id is None:
        return None
    try:
        data = rpc.search_user_orders(user_id, None, None, None, None, PREFERENCE_ORDER_LIMIT)
        if not data or not data.get("orders"):
            return None
        names: dict[str, None] = {}
        for o in data["orders"]:
            for it in (o.get("items") or []):
                name = _blank_to_none(it.get("productName"))
                if name:
                    names[name] = None
        if not names:
            return None
        return "该用户历史购买(仅作偏好参考,不要生硬复述):" + "、".join(names)
    except Exception as e:  # noqa: BLE001
        log.warning("[tool] 读取历史购买偏好失败 userId=%s : %s", user_id, e)
        return None


def recommend_products(keyword: str | None = None, minPrice=None, maxPrice=None,
                       limit: int | None = None) -> str:
    kw = _blank_to_none(keyword)
    size = DEFAULT_RECOMMEND_LIMIT if (limit is None or limit < RECOMMEND_LIMIT_MIN) \
        else min(limit, RECOMMEND_LIMIT_MAX)
    try:
        # 刻意不查库存:库存要对每个商品单独发一次调用(串行),推荐 10 个就是 10 次阻塞,
        # 配合 SSE 的 120s 超时能把整条流拖垮。推荐场景关心「合不合适」,库存让用户对具体一款再问。
        rows = rpc.recommend_products(kw, minPrice, maxPrice, size)

        sb: list[str] = []
        # 历史购买偏好(未登录/无订单时为空):让推荐能结合「他买过什么」,而不只是当次关键词
        preference = _recent_purchase_hint()
        if preference:
            sb.append(preference + "\n")

        if not rows:
            miss = ["没有找到符合条件的在售商品"]
            if kw is not None:
                miss.append(f"(关键词「{kw}」")
                if maxPrice is not None:
                    miss.append(f"、预算 ¥{_amount(maxPrice)} 以内")
                miss.append(")")
            miss.append("。请如实告知用户,并建议放宽预算或换个说法;不要编造商品。")
            return "".join(miss)

        sb.append(f"候选商品(按销量排序,共 {len(rows)} 款):\n")
        for p in rows:
            line = f"- {_txt(p.get('productName'))}"
            brand = _blank_to_none(p.get("brand"))
            if brand:
                line += f"({brand})"
            line += f" | 售价 ¥{_amount(p.get('price'))}"
            if _is_seckill(p):
                line += f" | 秒杀价 ¥{_amount(p.get('seckillPrice'))}(优先报这个)"
            if p.get("num") is not None:
                line += f" | 已售 {_num(p.get('num'))} 件"
            desc = _blank_to_none(p.get("description"))
            if desc:
                line += f" | 简介:{desc}"
            sb.append(line + "\n")
        sb.append("说明:这里没有查实时库存(要用户对某一款具体问『还有货吗』时再查);"
                  "「已售 N 件」是历史销量,不是库存。推荐时请结合用户的需求给出 2-3 款并说明各自适合谁,"
                  "不要把所有候选都念一遍。")

        sid = _session_id()
        if sid and rows[0].get("productName"):
            session.remember(sid, "lastProductName", str(rows[0]["productName"]))
        return "".join(sb)
    except Exception as e:  # noqa: BLE001
        log.error("[tool] 商品推荐调用失败 keyword=%s maxPrice=%s : %s", kw, maxPrice, e)
        return PRODUCT_DOWN


# ---------------------------------------------------------------- 转人工

def transfer_to_human(reason: str | None = None) -> str:
    session_id = _session_id()
    if not session_id or not session_id.strip():
        return "暂未识别到会话,无法标记转人工,请让用户重试或提供订单号。"
    r = _blank_to_none(reason) or "用户要求转人工"
    session.mark_transferred(session_id, r)
    log.info("[tool] 会话标记转人工 sessionId=%s reason=%s", session_id, r)
    return ("已为您转接人工客服。人工客服会在稍后接入,请保持在线;"
            "如需尽快处理,可留下手机号或订单号(客服热线 400-800-8888)。")


# ---------------------------------------------------------------- 参数 schema

class QueryMyOrdersArgs(BaseModel):
    productKeyword: str | None = Field(
        None, description="商品名称关键词,如 手机、耳机;用户没提具体商品就不传")
    dateFrom: str | None = Field(
        None, description="下单时间起,格式 yyyy-MM-dd;用户说『上周/这个月』等相对时间时,"
                          "按系统提示里的【当前时间】换算好再传")
    dateTo: str | None = Field(
        None, description="下单时间止,格式 yyyy-MM-dd(含当天);只查某一天时与 dateFrom 传同一天")
    status: int | None = Field(
        None, description="订单状态:0待支付 1已支付 2已取消 3已完成;用户没指定状态就不传")
    limit: int | None = Field(
        None, description="最多返回几单,默认 10;用户说『所有订单』时可适当加大到 20")


class QueryOrderByOrderNoArgs(BaseModel):
    orderNo: str = Field(description="订单号,形如 ORD 开头的字符串")


class QueryProductByNameArgs(BaseModel):
    productName: str = Field(description="商品名称,如:华为 Mate 70、iPhone 16")


class RecommendProductsArgs(BaseModel):
    keyword: str | None = Field(
        None, description="需求关键词,如 耳机、降噪、手机、显示器;用户只给了预算没给品类就不传")
    minPrice: float | None = Field(None, description="预算下限(元);用户没提就不传")
    maxPrice: float | None = Field(None, description="预算上限(元);用户说『预算 500 以内』就传 500")
    limit: int | None = Field(None, description="最多推荐几款,默认 5")


class TransferToHumanArgs(BaseModel):
    reason: str | None = Field(None, description="用户转人工的原因,如:投诉物流慢")


# md 缺失时的回落文案 —— 与 Java 版 @Tool(description=…) 逐字一致
_FALLBACK_DESC = {
    "queryMyOrders":
        "查询当前登录用户自己的订单列表,不需要订单号。用户问『我的订单』『我买的东西到哪了』"
        "『最近买了什么』『上周/这个月买的东西』『花了多少钱』时调用。支持按商品名模糊、按下单时间区间、按状态过滤。",
    "queryOrderByOrderNo":
        "按订单号查询订单的实时状态与商品明细。仅在用户主动报出订单号时才调用;"
        "用户没给订单号时不要调用本工具,改用 queryMyOrders。",
    "queryProductByName":
        "按商品名称查询单款商品的实时信息(售价/秒杀价/在售状态/库存状态)。用户询问某款具体商品"
        "多少钱、有没有货、什么配置时调用;名称支持模糊匹配。用户表达的是需求/预算/用途、要你『推荐』时,"
        "不要用本工具,改用 recommendProducts。",
    "recommendProducts":
        "根据用户的需求/预算推荐在售商品,并参考该用户的历史购买偏好。用户说『我想买个…』"
        "『有什么推荐的』『预算 N 以内买个…』『想换个…』时调用。查某一款具体商品的参数/库存请用 queryProductByName。",
    "transferToHuman":
        "用户明确表示要转人工客服/找真人/投诉/不想和机器人沟通时调用,用于把当前会话标记为已转人工并记录原因。",
}


def _description(name: str) -> str:
    """优先用 skills/<工具名>.md 的 front-matter description(与 Java 版一致)。"""
    doc = prompts.skill_for(name)
    if doc and doc.description.strip():
        return doc.description.strip()
    return _FALLBACK_DESC[name]


def build_tools() -> list[StructuredTool]:
    """按 Java 版的注册顺序构建工具列表(order → product → transfer)。"""
    specs = [
        ("queryMyOrders", query_my_orders, QueryMyOrdersArgs),
        ("queryOrderByOrderNo", query_order_by_order_no, QueryOrderByOrderNoArgs),
        ("queryProductByName", query_product_by_name, QueryProductByNameArgs),
        ("recommendProducts", recommend_products, RecommendProductsArgs),
        ("transferToHuman", transfer_to_human, TransferToHumanArgs),
    ]
    return [
        StructuredTool.from_function(
            func=fn,
            name=name,
            description=_description(name),
            args_schema=schema,
        )
        for name, fn, schema in specs
    ]


def tools_by_name() -> dict[str, StructuredTool]:
    """工具名 → 工具。名字与 `skills/*.md` 文件名、Java 版方法名三方一致。"""
    return {t.name: t for t in build_tools()}
