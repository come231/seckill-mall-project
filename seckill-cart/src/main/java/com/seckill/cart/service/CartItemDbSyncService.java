package com.seckill.cart.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.seckill.cart.dto.CartItemDTO;
import com.seckill.cart.entity.CartItem;
import com.seckill.cart.mapper.CartItemMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

/**
 * 已登录用户购物车与 MySQL 同步：与 Redis 双写，以 Redis 为读侧热数据，库表为持久化兜底。
 */
@Slf4j
@Service
public class CartItemDbSyncService extends ServiceImpl<CartItemMapper, CartItem> {

    @Autowired
    @Lazy
    private CartItemDbSyncService self;

    public CartItem findActive(Long userId, Long productId) {
        if (userId == null || productId == null) {
            return null;
        }
        return getOne(
                        new LambdaQueryWrapper<CartItem>()
                                        .eq(CartItem::getUserId, userId)
                                        .eq(CartItem::getProductId, productId)
                                        .eq(CartItem::getDeleted, 0)
                                        .last("LIMIT 1"));
    }

    /**
     * 按用户+商品取最近一条（含已软删），用于“复活”或更新
     */
    public CartItem findLastByUserAndProduct(Long userId, Long productId) {
        if (userId == null || productId == null) {
            return null;
        }
        return getOne(
                        new LambdaQueryWrapper<CartItem>()
                                        .eq(CartItem::getUserId, userId)
                                        .eq(CartItem::getProductId, productId)
                                        .orderByDesc(CartItem::getId)
                                        .last("LIMIT 1"));
    }

    /**
     * 插入或更新一条明细（与 Redis 中该行一致）
     */
    @Transactional(rollbackFor = Exception.class)
    public void upsertFromDto(Long userId, CartItemDTO dto) {
        if (userId == null || dto == null || dto.getProductId() == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        CartItem exist = findLastByUserAndProduct(userId, dto.getProductId());
        CartItem row = toEntity(userId, dto);
        if (exist == null) {
            if (row.getSkuId() == null) {
                row.setSkuId(0L);
            }
            row.setDeleted(0);
            if (row.getCreateTime() == null) {
                row.setCreateTime(now);
            }
            row.setUpdateTime(now);
            save(row);
        } else {
            row.setId(exist.getId());
            if (exist.getCreateTime() != null) {
                row.setCreateTime(exist.getCreateTime());
            } else {
                row.setCreateTime(now);
            }
            row.setUpdateTime(now);
            row.setDeleted(0);
            updateById(row);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void softDelete(Long userId, Long productId) {
        if (userId == null || productId == null) {
            return;
        }
        update(
                        null,
                        new LambdaUpdateWrapper<CartItem>()
                                        .eq(CartItem::getUserId, userId)
                                        .eq(CartItem::getProductId, productId)
                                        .eq(CartItem::getDeleted, 0)
                                        .set(CartItem::getDeleted, 1)
                                        .set(CartItem::getUpdateTime, LocalDateTime.now()));
    }

    @Transactional(rollbackFor = Exception.class)
    public void clearUser(Long userId) {
        if (userId == null) {
            return;
        }
        update(
                        null,
                        new LambdaUpdateWrapper<CartItem>()
                                        .eq(CartItem::getUserId, userId)
                                        .eq(CartItem::getDeleted, 0)
                                        .set(CartItem::getDeleted, 1)
                                        .set(CartItem::getUpdateTime, LocalDateTime.now()));
    }

    /**
     * 以当前 Redis 全量状态为准，与数据库对齐（含删除 Redis 中已不存在的行）
     */
    @Transactional(rollbackFor = Exception.class)
    public void reconcileWithDtos(Long userId, List<CartItemDTO> redisLines) {
        if (userId == null) {
            return;
        }
        if (CollectionUtils.isEmpty(redisLines)) {
            self.clearUser(userId);
            return;
        }
        java.util.Set<Long> keep = redisLines.stream()
                        .map(CartItemDTO::getProductId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
        List<CartItem> active = list(
                        new LambdaQueryWrapper<CartItem>()
                                        .eq(CartItem::getUserId, userId)
                                        .eq(CartItem::getDeleted, 0));
        for (CartItem row : active) {
            if (!keep.contains(row.getProductId())) {
                self.softDelete(userId, row.getProductId());
            }
        }
        for (CartItemDTO dto : redisLines) {
            if (dto.getProductId() != null) {
                self.upsertFromDto(userId, dto);
            }
        }
    }

    public List<CartItem> listActiveByUserId(Long userId) {
        if (userId == null) {
            return java.util.Collections.emptyList();
        }
        return list(
                        new LambdaQueryWrapper<CartItem>()
                                        .eq(CartItem::getUserId, userId)
                                        .eq(CartItem::getDeleted, 0)
                                        .orderByDesc(CartItem::getUpdateTime));
    }

    private static CartItem toEntity(Long userId, CartItemDTO dto) {
        CartItem e = new CartItem();
        e.setUserId(userId);
        e.setProductId(dto.getProductId());
        e.setSkuId(dto.getSkuId() != null ? dto.getSkuId() : 0L);
        e.setProductName(nvl(dto.getProductName(), ""));
        e.setProductImage(nvl(dto.getProductImage(), ""));
        e.setPrice(dto.getPrice() != null ? dto.getPrice() : java.math.BigDecimal.ZERO);
        e.setQuantity(dto.getQuantity() != null ? dto.getQuantity() : 0);
        e.setSelected(dto.getSelected() != null ? dto.getSelected() : 1);
        e.setProductStatus(dto.getProductStatus() != null ? dto.getProductStatus() : 1);
        e.setStockNum(dto.getStockNum() != null ? dto.getStockNum() : 0);
        return e;
    }

    private static String nvl(String s, String d) {
        return s == null ? d : s;
    }
}
