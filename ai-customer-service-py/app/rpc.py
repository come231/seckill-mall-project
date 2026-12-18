"""商城数据访问抽象层。

**为什么要有这一层**:`tools.py` 面向的是「提示词合同」——字段名写在 `skills/*.md` 里、
被模型照着用,被评测断言。底层是 Dubbo 还是别的什么,工具类不该知道。所以:

- 失败语义收敛成一个 :class:`RpcUnavailable`(对应 Java 的 `MsRpcUnavailableException`),
  工具类只需要一层 `except Exception` 兜底话术,不必分判「超时 / provider 抛异常 / code!=200」;
- 字段名与 Java 提示词合同 record **逐字一致**(productName / seckillPrice / orderNo …),
  阶段 2 换成 Dubbo 时按同一套键名收发 JSON,工具类零改动。

**阶段 1 是占位实现**:商城微服务与 Nacos 都没起,这里一律抛 RpcUnavailable,
于是工具类回落到既有的「…服务暂时不可用,请稍后再试,或让我为您转人工客服。」文案 ——
与 Java 版在商城不可用时的表现完全一致。对话/RAG/记忆/管理端不受影响。

阶段 2 只需替换 :data:`_BACKEND`,把 `ReferenceConfig` 接进来(见 `docs` 里的改造说明)。
"""

from __future__ import annotations

import logging

log = logging.getLogger(__name__)


class RpcUnavailable(Exception):
    """商城侧链路故障或返回业务失败。

    工具类不需要区分具体成因;`what` 只用于日志定位(「订单检索」「商品搜索」…)。
    """


class PlaceholderBackend:
    """阶段 1 后端:一律不可用。

    刻意**不**直连业务库:Java 版 A2 起已经把商品/订单/库存收口到微服务只读接口,
    绕过去直查表等于把两套口径的分叉重新引回来(库存量、价格、订单状态编码都会各说各话)。
    """

    def _down(self, what: str):
        raise RpcUnavailable(f"{what}:商城微服务未接入(阶段 1 占位实现,阶段 2 走 Dubbo)")

    def search_user_orders(self, user_id, keyword, date_from, date_to, status, limit):
        self._down("订单检索")

    def detail_by_order_no(self, order_no, user_id):
        self._down("订单详情查询")

    def search_products(self, keyword):
        self._down("商品搜索")

    def all_on_shelf(self):
        self._down("商品全量查询")

    def recommend_products(self, keyword, min_price, max_price, limit):
        self._down("商品推荐")

    def get_stock(self, product_id):
        self._down("库存查询")


_BACKEND = PlaceholderBackend()


# ---------------------------------------------------------------- 工具类用的门面

def search_user_orders(user_id: int | None, keyword: str | None, date_from: str | None,
                       date_to: str | None, status: int | None,
                       limit: int | None) -> dict | None:
    """按用户检索订单(客服「不用订单号查订单」的主入口)。条件全可空,空则不加该条件。

    返回 ``{"total": int, "totalAmount": ..., "orders": [...]}``;
    返回 None 表示服务端未返回,``orders`` 为空列表表示确实没查到。

    :raises RpcUnavailable: 订单服务不可用
    """
    return _BACKEND.search_user_orders(user_id, keyword, date_from, date_to, status, limit)


def detail_by_order_no(order_no: str, user_id: int | None) -> dict | None:
    """按订单号查完整订单(含明细)。

    :param user_id: 归属校验;非空时只返回该用户自己的订单
    :return: None 表示订单不存在或不属于该用户(**正常业务结果,不是错误**)
    :raises RpcUnavailable: 订单服务不可用
    """
    return _BACKEND.detail_by_order_no(order_no, user_id)


def search_products(keyword: str) -> list[dict]:
    """按名称模糊搜索在售商品(最多 5 条)。返回空列表,不会 None。"""
    return _BACKEND.search_products(keyword) or []


def all_on_shelf() -> list[dict]:
    """在售商品全量(知识库商品同步用)。返回空列表,不会 None。"""
    return _BACKEND.all_on_shelf() or []


def recommend_products(keyword: str | None, min_price=None, max_price=None,
                       limit: int | None = None) -> list[dict]:
    """按需求推荐在售商品(关键词匹配 商品名/品牌/描述/分类名;价格按到手价过滤,销量倒序)。"""
    return _BACKEND.recommend_products(keyword, min_price, max_price, limit) or []


def get_stock(product_id: int | None) -> dict | None:
    """按商品 ID 查库存(只读,不做任何扣减/预热副作用)。

    :return: None 表示该商品还没有库存行(**正常业务结果,不是错误**)
    :raises RpcUnavailable: 库存服务不可用
    """
    if product_id is None:
        return None
    return _BACKEND.get_stock(product_id)
