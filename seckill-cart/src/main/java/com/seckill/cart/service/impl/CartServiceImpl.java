package com.seckill.cart.service.impl;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.TypeReference;
import com.seckill.cart.dto.CartDTO;
import com.seckill.cart.dto.CartImportLineRequest;
import com.seckill.cart.dto.CartItemDTO;
import com.seckill.cart.entity.CartItem;
import com.seckill.rpc.api.product.ProductRpcService;
import org.apache.dubbo.config.annotation.DubboReference;
import com.seckill.cart.service.CartItemDbSyncService;
import com.seckill.cart.service.CartService;
import com.seckill.common.core.Result;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.exception.ServiceException;
import com.seckill.common.util.RedisUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.math.BigDecimal;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 购物车服务实现类
 * 冷热分离混合存储：Redis（热）+ 数据库（冷）
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/26
 * @description TODO: 购物车服务实现类
 */
@Slf4j
@Service
public class CartServiceImpl implements CartService {

    @Autowired
    private RedisUtil redisUtil;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private CartItemDbSyncService cartItemDbSyncService;

    @DubboReference
    private ProductRpcService productRpcService;

    @Value("${cart.redis.key-prefix:cart:user:}")
    private String cartKeyPrefix;

    @Value("${cart.redis.expire-days:90}")
    private int cartExpireDays;

    @Value("${cart.cookie.name:cart_token}")
    private String cartCookieName;

    @Value("${cart.cookie.expire-days:7}")
    private int cartCookieExpireDays;

    /**
     * 留空则不设置 Domain，便于 127.0.0.1 与域名混用；生产可配置为 .example.com
     */
    @Value("${cart.cookie.domain:}")
    private String cartCookieDomain;

    @Value("${cart.cookie.path:/}")
    private String cartCookiePath;

    /**
     * description TODO: 添加商品到购物车
     *
     * @param userId
     *            用户ID
     * @param productId
     *            商品ID
     * @param quantity
     *            数量
     * @param request
     *            HTTP请求
     * @param response
     *            HTTP响应
     * @return 操作结果
     */
    @Override
    public Result addToCart(Long userId, Long productId, Integer quantity,
                    HttpServletRequest request, HttpServletResponse response) {
        if (productId == null || quantity == null || quantity <= 0) {
            throw new ServiceException("参数错误");
        }

        // 查询商品信息（Dubbo RPC）
        ProductDTO product = getProductInfo(productId);
        if (product == null) {
            throw new ServiceException("商品不存在");
        }
        if (product.getStatus() == null || product.getStatus() == 0) {
            throw new ServiceException("商品已下架");
        }

        // 未登录用户 - 存Cookie
        if (userId == null) {
            return addToCookieCart(product, quantity, request, response);
        }

        // 已登录用户 - 存Redis
        return addToRedisCart(userId, product, quantity);
    }

    /**
     * 添加到Cookie购物车（未登录用户）
     */
    private Result addToCookieCart(ProductDTO product, Integer quantity,
                    HttpServletRequest request, HttpServletResponse response) {
        List<CartItemDTO> cartItems = getCartFromCookie(request);

        // 查找是否已存在
        boolean exists = false;
        for (CartItemDTO item : cartItems) {
            if (item.getProductId().equals(product.getId())) {
                item.setQuantity(item.getQuantity() + quantity);
                item.setUpdateTime(LocalDateTime.now());
                exists = true;
                break;
            }
        }

        // 新增商品
        if (!exists) {
            CartItemDTO newItem = convertToCartItem(product, quantity);
            cartItems.add(newItem);
        }

        // 保存到Cookie
        saveCartToCookie(cartItems, response);

        return Result.success("添加成功");
    }

    /**
     * 添加到Redis购物车（已登录用户），并同步写入 MySQL
     */
    private Result addToRedisCart(Long userId, ProductDTO product, Integer quantity) {
        String cartKey = cartKeyPrefix + userId;
        String itemKey = String.valueOf(product.getId());

        Object cached = redisUtil.hget(cartKey, itemKey);
        CartItemDTO before = cached == null ? null : JSON.parseObject(cached.toString(), CartItemDTO.class);
        CartItemDTO newState;
        if (before != null) {
            newState = new CartItemDTO();
            newState.setId(before.getId());
            newState.setUserId(before.getUserId());
            newState.setProductId(before.getProductId());
            newState.setSkuId(before.getSkuId());
            newState.setProductName(before.getProductName());
            newState.setProductImage(before.getProductImage());
            newState.setPrice(before.getPrice());
            newState.setCurrentPrice(before.getCurrentPrice());
            newState.setQuantity(before.getQuantity() + quantity);
            newState.setSelected(before.getSelected());
            newState.setProductStatus(before.getProductStatus());
            newState.setStockNum(before.getStockNum());
            newState.setAddTime(before.getAddTime());
            newState.setUpdateTime(LocalDateTime.now());
        } else {
            newState = convertToCartItem(product, quantity);
        }

        try {
            cartItemDbSyncService.upsertFromDto(userId, newState);
        } catch (Exception e) {
            log.error("购物车写入数据库失败 userId={} productId={}", userId, product.getId(), e);
            throw new ServiceException("购物车保存失败，请重试");
        }
        try {
            redisUtil.hset(cartKey, itemKey, JSON.toJSONString(newState), cartExpireDays, TimeUnit.DAYS);
            redisUtil.expire(cartKey, cartExpireDays, TimeUnit.DAYS);
        } catch (Exception e) {
            log.error("购物车写入Redis失败 userId={} productId={}", userId, product.getId(), e);
            try {
                if (before == null) {
                    cartItemDbSyncService.softDelete(userId, product.getId());
                } else {
                    cartItemDbSyncService.upsertFromDto(userId, before);
                }
            } catch (Exception ex) {
                log.error("双写回滚DB失败", ex);
            }
            throw new ServiceException("购物车保存失败，请重试");
        }

        return Result.success("添加成功");
    }

    /**
     * description TODO: 修改购物车商品数量
     *
     * @param userId
     *            用户ID
     * @param productId
     *            商品ID
     * @param quantity
     *            新数量
     * @return 操作结果
     */
    @Override
    public Result updateQuantity(Long userId, Long productId, Integer quantity, HttpServletRequest request,
                    HttpServletResponse response) {
        if (quantity == null || quantity < 0) {
            throw new ServiceException("数量错误");
        }

        // 数量为0，删除商品
        if (quantity == 0) {
            return removeFromCart(userId, productId, request, response);
        }

        if (userId == null) {
            List<CartItemDTO> items = getCartFromCookie(request);
            boolean found = false;
            for (CartItemDTO item : items) {
                if (item.getProductId().equals(productId)) {
                    item.setQuantity(quantity);
                    item.setUpdateTime(LocalDateTime.now());
                    found = true;
                    break;
                }
            }
            if (!found) {
                throw new ServiceException("购物车中不存在该商品");
            }
            saveCartToCookie(items, response);
            return Result.success("修改成功");
        }

        String cartKey = cartKeyPrefix + userId;
        String itemKey = String.valueOf(productId);

        Object cached = redisUtil.hget(cartKey, itemKey);
        if (cached == null) {
            throw new ServiceException("购物车中不存在该商品");
        }

        CartItemDTO before = JSON.parseObject(cached.toString(), CartItemDTO.class);
        CartItemDTO item = JSON.parseObject(cached.toString(), CartItemDTO.class);
        item.setQuantity(quantity);
        item.setUpdateTime(LocalDateTime.now());

        try {
            cartItemDbSyncService.upsertFromDto(userId, item);
        } catch (Exception e) {
            log.error("购物车改数量落库失败 userId={} productId={}", userId, productId, e);
            throw new ServiceException("修改失败，请重试");
        }
        try {
            redisUtil.hset(cartKey, itemKey, JSON.toJSONString(item), cartExpireDays, TimeUnit.DAYS);
        } catch (Exception e) {
            try {
                cartItemDbSyncService.upsertFromDto(userId, before);
            } catch (Exception ex) {
                log.error("改数量后回滚DB失败", ex);
            }
            throw new ServiceException("修改失败，请重试");
        }

        return Result.success("修改成功");
    }

    /**
     * description TODO: 删除购物车商品
     *
     * @param userId
     *            用户ID
     * @param productId
     *            商品ID
     * @return 操作结果
     */
    @Override
    public Result removeFromCart(Long userId, Long productId, HttpServletRequest request,
                    HttpServletResponse response) {
        if (userId == null) {
            List<CartItemDTO> items = getCartFromCookie(request);
            items.removeIf(item -> item.getProductId().equals(productId));
            saveCartToCookie(items, response);
            return Result.success("删除成功");
        }

        String cartKey = cartKeyPrefix + userId;
        String itemKey = String.valueOf(productId);
        Object cached = redisUtil.hget(cartKey, itemKey);
        CartItemDTO before = cached == null ? null : JSON.parseObject(cached.toString(), CartItemDTO.class);
        if (before == null) {
            return Result.success("删除成功");
        }
        try {
            redisUtil.hdel(cartKey, itemKey);
        } catch (Exception e) {
            log.error("Redis删除失败", e);
            throw new ServiceException("删除失败，请重试");
        }
        try {
            cartItemDbSyncService.softDelete(userId, productId);
        } catch (Exception e) {
            log.error("数据库删除失败，尝试恢复 Redis", e);
            try {
                redisUtil.hset(cartKey, itemKey, JSON.toJSONString(before), cartExpireDays, TimeUnit.DAYS);
            } catch (Exception ex) {
                log.error("恢复 Redis 失败", ex);
            }
            throw new ServiceException("删除失败，请重试");
        }

        return Result.success("删除成功");
    }

    /**
     * description TODO: 批量删除购物车商品
     *
     * @param userId
     *            用户ID
     * @param productIds
     *            商品ID列表
     * @return 操作结果
     */
    @Override
    public Result batchRemove(Long userId, List<Long> productIds, HttpServletRequest request,
                    HttpServletResponse response) {
        if (userId == null) {
            if (CollectionUtils.isEmpty(productIds)) {
                return Result.success("删除成功");
            }
            List<CartItemDTO> items = getCartFromCookie(request);
            Set<Long> idSet = new HashSet<>(productIds);
            items.removeIf(item -> idSet.contains(item.getProductId()));
            saveCartToCookie(items, response);
            return Result.success("删除成功");
        }

        for (Long productId : productIds) {
            removeFromCart(userId, productId, request, response);
        }

        return Result.success("删除成功");
    }

    /**
     * description TODO: 选中/取消选中商品
     *
     * @param userId
     *            用户ID
     * @param productId
     *            商品ID
     * @param selected
     *            是否选中
     * @return 操作结果
     */
    @Override
    public Result selectItem(Long userId, Long productId, Boolean selected, HttpServletRequest request,
                    HttpServletResponse response) {
        if (userId == null) {
            List<CartItemDTO> items = getCartFromCookie(request);
            if (productId == null) {
                for (CartItemDTO item : items) {
                    item.setSelected(Boolean.TRUE.equals(selected) ? 1 : 0);
                }
            } else {
                boolean found = false;
                for (CartItemDTO item : items) {
                    if (item.getProductId().equals(productId)) {
                        item.setSelected(Boolean.TRUE.equals(selected) ? 1 : 0);
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    throw new ServiceException("购物车中不存在该商品");
                }
            }
            saveCartToCookie(items, response);
            return Result.success("操作成功");
        }

        String cartKey = cartKeyPrefix + userId;

        // 全选/取消全选
        if (productId == null) {
            Map<Object, Object> entries = redisUtil.hmget(cartKey);
            for (Map.Entry<Object, Object> entry : entries.entrySet()) {
                CartItemDTO item = JSON.parseObject(entry.getValue().toString(), CartItemDTO.class);
                item.setSelected(selected ? 1 : 0);
                redisUtil.hset(cartKey, entry.getKey().toString(),
                                JSON.toJSONString(item), cartExpireDays, TimeUnit.DAYS);
            }
            try {
                cartItemDbSyncService.reconcileWithDtos(userId, getCartFromRedis(userId));
            } catch (Exception e) {
                log.error("勾选状态落库失败 userId={}", userId, e);
                throw new ServiceException("操作失败，请重试");
            }
            return Result.success("操作成功");
        }

        // 单个商品
        String itemKey = String.valueOf(productId);
        Object cached = redisUtil.hget(cartKey, itemKey);
        if (cached == null) {
            throw new ServiceException("购物车中不存在该商品");
        }

        CartItemDTO item = JSON.parseObject(cached.toString(), CartItemDTO.class);
        item.setSelected(selected ? 1 : 0);

        try {
            cartItemDbSyncService.upsertFromDto(userId, item);
        } catch (Exception e) {
            log.error("勾选单商品落库失败 userId={} productId={}", userId, productId, e);
            throw new ServiceException("操作失败，请重试");
        }
        redisUtil.hset(cartKey, itemKey, JSON.toJSONString(item), cartExpireDays, TimeUnit.DAYS);

        return Result.success("操作成功");
    }

    /**
     * description TODO: 获取购物车列表
     *
     * @param userId
     *            用户ID
     * @param request
     *            HTTP请求
     * @return 购物车数据
     */
    @Override
    public Result<CartDTO> getCart(Long userId, HttpServletRequest request) {
        List<CartItemDTO> items;

        if (userId == null) {
            // 未登录从Cookie读取
            items = getCartFromCookie(request);
        } else {
            // 已登录：先读 Redis，空则自 MySQL 回源并回写 Redis
            items = getCartFromRedis(userId);
            if (CollectionUtils.isEmpty(items)) {
                items = loadAndWarmFromDbToRedis(userId);
            }
        }

        // 实时校验价格、库存、上下架状态
        validateCartItems(items);

        // 组装购物车DTO
        CartDTO cartDTO = assembleCartDTO(items);

        return Result.success(cartDTO);
    }

    /**
     * description TODO: 获取购物车商品数量
     *
     * @param userId
     *            用户ID
     * @param request
     *            HTTP请求
     * @return 商品数量
     */
    @Override
    public Result<Integer> getCartCount(Long userId, HttpServletRequest request) {
        CartDTO cart = getCart(userId, request).getData();
        if (cart == null) {
            return Result.success(0);
        }
        return Result.success(cart.getTotalQuantity());
    }

    /**
     * description TODO: 清空购物车
     *
     * @param userId
     *            用户ID
     * @return 操作结果
     */
    @Override
    public Result clearCart(Long userId, HttpServletRequest request, HttpServletResponse response) {
        if (userId == null) {
            clearCartCookie(response);
            return Result.success("清空成功");
        }

        List<CartItemDTO> backup = getCartFromRedis(userId);
        String cartKey = cartKeyPrefix + userId;
        try {
            cartItemDbSyncService.clearUser(userId);
        } catch (Exception e) {
            log.error("清空购物车落库失败 userId={}", userId, e);
            throw new ServiceException("清空失败，请重试");
        }
        try {
            redisUtil.del(cartKey);
        } catch (Exception e) {
            log.error("清空Redis失败，尝试从备份恢复", e);
            for (CartItemDTO d : backup) {
                try {
                    cartItemDbSyncService.upsertFromDto(userId, d);
                    redisUtil.hset(cartKey, String.valueOf(d.getProductId()), JSON.toJSONString(d), cartExpireDays,
                                    TimeUnit.DAYS);
                } catch (Exception ex) {
                    log.error("恢复购物车失败", ex);
                }
            }
            throw new ServiceException("清空失败，请重试");
        }

        return Result.success("清空成功");
    }

    /**
     * description TODO: 登录合并购物车
     *
     * @param userId
     *            用户ID
     * @param request
     *            HTTP请求
     * @param response
     *            HTTP响应
     * @return 操作结果
     */
    @Override
    public Result mergeCart(Long userId, HttpServletRequest request, HttpServletResponse response) {
        // 1. 获取Cookie购物车
        List<CartItemDTO> cookieCart = getCartFromCookie(request);

        if (CollectionUtils.isEmpty(cookieCart)) {
            return Result.success("无需合并");
        }

        // 2. 获取用户原有Redis购物车
        String cartKey = cartKeyPrefix + userId;
        Map<Object, Object> redisCart = redisUtil.hmget(cartKey);

        // 3. 合并规则：同sku叠加数量，不同sku新增
        for (CartItemDTO cookieItem : cookieCart) {
            String itemKey = String.valueOf(cookieItem.getProductId());
            Object redisItem = redisCart.get(itemKey);

            if (redisItem != null) {
                // 已存在，叠加数量
                CartItemDTO existItem = JSON.parseObject(redisItem.toString(), CartItemDTO.class);
                existItem.setQuantity(existItem.getQuantity() + cookieItem.getQuantity());
                existItem.setUpdateTime(LocalDateTime.now());
                redisUtil.hset(cartKey, itemKey, JSON.toJSONString(existItem), cartExpireDays, TimeUnit.DAYS);
            } else {
                // 不存在，新增
                cookieItem.setUpdateTime(LocalDateTime.now());
                redisUtil.hset(cartKey, itemKey, JSON.toJSONString(cookieItem), cartExpireDays, TimeUnit.DAYS);
            }
        }

        // 4. 清空Cookie购物车
        clearCartCookie(response);
        try {
            redisUtil.expire(cartKey, cartExpireDays, TimeUnit.DAYS);
        } catch (Exception ignored) {
        }
        // 5. 合并结果同步至 MySQL（与 Redis 一致）
        try {
            cartItemDbSyncService.reconcileWithDtos(userId, getCartFromRedis(userId));
        } catch (Exception e) {
            log.error("合并后购物车落库失败 userId={}", userId, e);
            throw new ServiceException("合并后同步数据失败，请重试或刷新");
        }

        log.info("购物车合并成功，userId={}, 合并商品数={}", userId, cookieCart.size());

        return Result.success("合并成功");
    }

    /**
     * description TODO: 获取选中商品列表
     *
     * @param userId
     *            用户ID
     * @return 选中商品列表
     */
    @Override
    public Result<List<CartItemDTO>> getSelectedItems(Long userId, HttpServletRequest request) {
        List<CartItemDTO> items;
        if (userId == null) {
            items = getCartFromCookie(request);
        } else {
            items = getCartFromRedis(userId);
            if (CollectionUtils.isEmpty(items)) {
                items = loadAndWarmFromDbToRedis(userId);
            }
        }
        List<CartItemDTO> selectedItems = items.stream()
                        .filter(item -> item.getSelected() != null && item.getSelected() == 1)
                        .collect(Collectors.toList());

        return Result.success(selectedItems);
    }

    /**
     * description TODO: 同步购物车到数据库
     *
     * @param userId
     *            用户ID
     */
    @Override
    public void syncCartToDb(Long userId) {
        if (userId == null) {
            return;
        }
        cartItemDbSyncService.reconcileWithDtos(userId, getCartFromRedis(userId));
    }

    @Override
    public Result batchImportFromLocal(Long userId, List<CartImportLineRequest> lines, HttpServletRequest request,
                    HttpServletResponse response) {
        if (userId == null) {
            return Result.error("请先登录");
        }
        if (CollectionUtils.isEmpty(lines)) {
            return Result.success("无需合并");
        }
        for (CartImportLineRequest line : lines) {
            if (line == null
                            || line.getProductId() == null
                            || line.getQuantity() == null
                            || line.getQuantity() <= 0) {
                continue;
            }
            try {
                Result r = addToCart(userId, line.getProductId(), line.getQuantity(), request, response);
                if (r == null || r.getCode() != 200) {
                    log.warn("合并行失败 productId={} msg={}", line.getProductId(), r != null ? r.getMsg() : null);
                }
            } catch (ServiceException e) {
                log.warn("合并行失败 productId={} : {}", line.getProductId(), e.getMessage());
            } catch (Exception e) {
                log.warn("合并行异常 productId={}", line.getProductId(), e);
            }
        }
        return Result.success("本机购物车已合并");
    }

    // ==================== 私有方法 ====================

    /**
     * Redis 无数据时，从 MySQL 拉取并写回 Redis（登录态读路径兜底）
     */
    private List<CartItemDTO> loadAndWarmFromDbToRedis(Long userId) {
        List<CartItem> rows = cartItemDbSyncService.listActiveByUserId(userId);
        if (rows.isEmpty()) {
            return new ArrayList<>();
        }
        String cartKey = cartKeyPrefix + userId;
        List<CartItemDTO> out = new ArrayList<>();
        for (CartItem row : rows) {
            CartItemDTO d = toDtoFromEntity(row);
            out.add(d);
            try {
                redisUtil.hset(
                                cartKey,
                                String.valueOf(d.getProductId()),
                                JSON.toJSONString(d),
                                cartExpireDays,
                                TimeUnit.DAYS);
            } catch (Exception e) {
                log.warn("DB 回源预热 Redis 失败 productId={}", d.getProductId(), e);
            }
        }
        try {
            redisUtil.expire(cartKey, cartExpireDays, TimeUnit.DAYS);
        } catch (Exception ignored) {
        }
        return out;
    }

    private static CartItemDTO toDtoFromEntity(CartItem e) {
        CartItemDTO d = new CartItemDTO();
        d.setId(e.getId());
        d.setUserId(e.getUserId());
        d.setProductId(e.getProductId());
        d.setSkuId(e.getSkuId());
        d.setProductName(e.getProductName());
        d.setProductImage(e.getProductImage());
        d.setPrice(e.getPrice());
        d.setCurrentPrice(e.getPrice());
        d.setQuantity(e.getQuantity());
        d.setSelected(e.getSelected() != null ? e.getSelected() : 1);
        d.setProductStatus(e.getProductStatus() != null ? e.getProductStatus() : 1);
        d.setStockNum(e.getStockNum() != null ? e.getStockNum() : 0);
        d.setAddTime(e.getCreateTime());
        d.setUpdateTime(e.getUpdateTime());
        return d;
    }

    /**
     * 从Cookie获取购物车
     */
    private List<CartItemDTO> getCartFromCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return new ArrayList<>();
        }

        for (Cookie cookie : cookies) {
            if (cartCookieName.equals(cookie.getName())) {
                String value = URLDecoder.decode(cookie.getValue(), StandardCharsets.UTF_8);
                if (StringUtils.hasText(value)) {
                    return JSON.parseObject(value, new TypeReference<List<CartItemDTO>>() {
                    });
                }
            }
        }

        return new ArrayList<>();
    }

    /**
     * 保存购物车到Cookie
     */
    private void saveCartToCookie(List<CartItemDTO> cartItems, HttpServletResponse response) {
        try {
            String value = URLEncoder.encode(JSON.toJSONString(cartItems), StandardCharsets.UTF_8);
            Cookie cookie = new Cookie(cartCookieName, value);
            if (StringUtils.hasText(cartCookieDomain)) {
                cookie.setDomain(cartCookieDomain);
            }
            cookie.setPath(cartCookiePath);
            cookie.setMaxAge(cartCookieExpireDays * 24 * 60 * 60);
            cookie.setHttpOnly(false); // 允许JS读取
            response.addCookie(cookie);
        } catch (Exception e) {
            log.error("保存购物车到Cookie失败", e);
        }
    }

    /**
     * 清空Cookie购物车
     */
    private void clearCartCookie(HttpServletResponse response) {
        Cookie cookie = new Cookie(cartCookieName, "");
        if (StringUtils.hasText(cartCookieDomain)) {
            cookie.setDomain(cartCookieDomain);
        }
        cookie.setPath(cartCookiePath);
        cookie.setMaxAge(0);
        response.addCookie(cookie);
    }

    /**
     * 从Redis获取购物车
     */
    private List<CartItemDTO> getCartFromRedis(Long userId) {
        String cartKey = cartKeyPrefix + userId;
        Map<Object, Object> entries = redisUtil.hmget(cartKey);

        if (CollectionUtils.isEmpty(entries)) {
            return new ArrayList<>();
        }

        return entries.values().stream()
                        .map(obj -> JSON.parseObject(obj.toString(), CartItemDTO.class))
                        .collect(Collectors.toList());
    }

    /**
     * 转换商品为购物车项
     */
    private CartItemDTO convertToCartItem(ProductDTO product, Integer quantity) {
        CartItemDTO item = new CartItemDTO();
        item.setProductId(product.getId());
        item.setProductName(product.getProductName());
        item.setProductImage(product.getImage());
        item.setPrice(product.getSeckillPrice() != null ? product.getSeckillPrice() : product.getPrice());
        item.setCurrentPrice(item.getPrice());
        item.setQuantity(quantity);
        item.setSelected(1); // 默认选中
        item.setProductStatus(product.getStatus());
        item.setAddTime(LocalDateTime.now());
        item.setUpdateTime(LocalDateTime.now());
        return item;
    }

    /**
     * 查询商品信息（Dubbo RPC）
     */
    private ProductDTO getProductInfo(Long productId) {
        try {
            Result<ProductDTO> res = productRpcService.getById(productId);
            if (res == null || res.getCode() != 200) {
                return null;
            }
            return res.getData();
        } catch (Exception e) {
            log.warn("拉取商品信息失败 productId={}", productId, e);
            return null;
        }
    }

    /**
     * 实时校验购物车商品
     */
    private void validateCartItems(List<CartItemDTO> items) {
        if (CollectionUtils.isEmpty(items)) {
            return;
        }

        for (CartItemDTO item : items) {
            // 查询实时商品信息
            ProductDTO product = getProductInfo(item.getProductId());

            if (product == null || product.getStatus() == null || product.getStatus() == 0) {
                item.setProductStatus(0); // 标记下架
            } else {
                item.setProductStatus(1);
                // 校验价格变动
                BigDecimal currentPrice = product.getSeckillPrice() != null
                                ? product.getSeckillPrice()
                                : product.getPrice();
                if (!currentPrice.equals(item.getPrice())) {
                    item.setCurrentPrice(currentPrice);
                    item.setPriceChanged(true);
                }
                // 校验库存
                // TODO: 查询实时库存
                item.setStockNum(100); // 模拟库存
                item.setStockInsufficient(item.getQuantity() > item.getStockNum());
            }
        }
    }

    /**
     * 组装购物车DTO
     */
    private CartDTO assembleCartDTO(List<CartItemDTO> items) {
        CartDTO cartDTO = new CartDTO();
        cartDTO.setItems(items);

        int totalQuantity = 0;
        int selectedQuantity = 0;
        BigDecimal selectedAmount = BigDecimal.ZERO;
        boolean allSelected = true;
        boolean hasInvalidItem = false;
        boolean hasStockInsufficient = false;
        boolean hasPriceChanged = false;

        for (CartItemDTO item : items) {
            totalQuantity += item.getQuantity();

            if (item.getSelected() != null && item.getSelected() == 1) {
                selectedQuantity += item.getQuantity();
                selectedAmount = selectedAmount.add(item.getSubtotal());
            } else {
                allSelected = false;
            }

            if (item.getProductStatus() == null || item.getProductStatus() == 0) {
                hasInvalidItem = true;
            }

            if (Boolean.TRUE.equals(item.getStockInsufficient())) {
                hasStockInsufficient = true;
            }

            if (Boolean.TRUE.equals(item.getPriceChanged())) {
                hasPriceChanged = true;
            }
        }

        cartDTO.setTotalQuantity(totalQuantity);
        cartDTO.setTotalType(items.size());
        cartDTO.setSelectedQuantity(selectedQuantity);
        cartDTO.setSelectedAmount(selectedAmount);
        cartDTO.setAllSelected(allSelected && !items.isEmpty());
        cartDTO.setHasInvalidItem(hasInvalidItem);
        cartDTO.setHasStockInsufficient(hasStockInsufficient);
        cartDTO.setHasPriceChanged(hasPriceChanged);

        return cartDTO;
    }
}
