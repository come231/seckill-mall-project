package com.seckill.product.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.seckill.common.constant.GlobalConstant;
import com.seckill.common.constant.RedisConstant;
import com.seckill.common.core.Result;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.dto.ProductSalesDelta;
import com.seckill.common.exception.ServiceException;
import com.seckill.common.util.*;
import com.seckill.product.entity.Product;
import com.seckill.product.mapper.ProductMapper;
import com.seckill.product.service.ProductService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 商品服务实现类
 * 处理商品查询、添加、更新等业务
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 商品业务实现类
 */
@Slf4j
@Service
public class ProductServiceImpl extends ServiceImpl<ProductMapper, Product> implements ProductService {

    @Resource
    private RedisUtil redisUtil;

    private static final Random random = new Random();
    @Autowired
    private RedissonUtil redissonUtil;

    /**
     * description TODO: 分页查询商品列表
     *
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @return 商品分页列表
     */
    @Override
    public Result list(Integer page, Integer size) {
        Page<Product> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Product::getStatus, 1).orderByDesc(Product::getCreateTime);
        Page<Product> productPage = page(pageParam, wrapper);
        return Result.success(productPage);
    }

    /**
     * description TODO: 按分类查询商品
     *
     * @param categoryId
     *            分类ID
     * @param page
     *            页码
     * @param size
     *            每页大小
     * @return 商品分页列表
     */
    @Override
    public Result listByCategory(Long categoryId, Integer page, Integer size) {
        Page<Product> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Product::getStatus, 1)
                        .eq(Product::getCategoryId, categoryId)
                        .orderByDesc(Product::getCreateTime);
        Page<Product> productPage = page(pageParam, wrapper);
        return Result.success(productPage);
    }

    /**
     * description TODO: 获取热销商品
     *
     * @param limit
     *            数量限制
     * @return 热销商品列表
     */
    @Override
    public Result getTopSales(Integer limit) {
        int n = (limit == null || limit < 1) ? 5 : Math.min(limit, 200);
        String zkey = RedisConstant.PRODUCT_HOT_SALES_ZSET;
        Long zc = redisUtil.zcard(zkey);
        if (Boolean.FALSE.equals(redisUtil.hasKey(zkey)) || zc == null || zc == 0L) {
            warmHotSalesZsetFromDb();
        }
        List<String> idStrs = redisUtil.zRevRangeByRankOrdered(zkey, 0, n - 1);
        if (idStrs == null || idStrs.isEmpty()) {
            return listTopSalesFromDatabase(n);
        }
        List<Long> ids = new ArrayList<>();
        for (String s : idStrs) {
            try {
                ids.add(Long.parseLong(s));
            } catch (NumberFormatException ignored) {
            }
        }
        if (ids.isEmpty()) {
            return listTopSalesFromDatabase(n);
        }
        List<Product> byIds = listByIds(ids);
        Map<Long, Product> map = byIds.stream().collect(Collectors.toMap(Product::getId, (p) -> p, (a, b) -> a));
        List<ProductDTO> out = new ArrayList<>();
        for (Long id : ids) {
            Product p = map.get(id);
            if (p != null && p.getStatus() != null && p.getStatus() == 1) {
                out.add(BeanConvertUtils.convert(p, ProductDTO.class));
            }
        }
        if (out.isEmpty()) {
            return listTopSalesFromDatabase(n);
        }
        return Result.success(out);
    }

    @PostConstruct
    public void preWarmHotSalesZset() {
        warmHotSalesZsetFromDb();
    }

    private void warmHotSalesZsetFromDb() {
        try {
            List<Product> list = lambdaQuery().eq(Product::getStatus, 1).list();
            for (Product p : list) {
                syncProductIntoHotZset(p);
            }
            log.info("热销榜 Zset 已预热, 上架商品数={}", list.size());
        } catch (Exception e) {
            log.error("预热热销榜 Zset 失败", e);
        }
    }

    private void syncProductIntoHotZset(Product p) {
        if (p == null || p.getId() == null) {
            return;
        }
        String m = p.getId().toString();
        if (p.getStatus() == null || p.getStatus() != 1) {
            redisUtil.zrem(RedisConstant.PRODUCT_HOT_SALES_ZSET, m);
            return;
        }
        long num = p.getNum() != null ? p.getNum() : 0L;
        redisUtil.zadd(RedisConstant.PRODUCT_HOT_SALES_ZSET, m, (double) num);
    }

    private Result listTopSalesFromDatabase(int limit) {
        List<Product> products = lambdaQuery()
                        .eq(Product::getStatus, 1)
                        .orderByDesc(Product::getNum)
                        .last("LIMIT " + limit)
                        .list();
        List<ProductDTO> productDTOList = products.stream()
                        .map((product) -> BeanConvertUtils.convert(product, ProductDTO.class))
                        .collect(Collectors.toList());
        return Result.success(productDTOList);
    }

    /**
     * description TODO: 带缓存查询商品详情
     *
     * @param id
     *            商品ID
     * @return 商品详情
     */
    @Override
    public Result getByIdWithCache(Long id) {
        String key = RedisConstant.PRODUCT_KEY + id;
        Object cached = redisUtil.get(key);
        if (cached != null) {
            return Result.success(cached);
        }
        Product product = getById(id);
        if (product == null) {
            throw new ServiceException("商品不存在");
        }
        if (product.getStatus() == 0) {
            throw new ServiceException("商品已下架");
        }
        ProductDTO productDTO = BeanConvertUtils.convert(product, ProductDTO.class);
        long expire = RedisConstant.EXPIRE + random.nextInt(5);
        redisUtil.set(key, productDTO, expire, TimeUnit.MINUTES);
        return Result.success(productDTO);
    }

    /**
     * description TODO: 获取秒杀商品列表
     *
     * @return 秒杀商品列表
     */
    @Override
    public Result seckillList() {
        List<Product> products = lambdaQuery()
                        .eq(Product::getStatus, 1)
                        .isNotNull(Product::getSeckillPrice)
                        .gt(Product::getSeckillPrice, BigDecimal.ZERO)
                        .orderByDesc(Product::getCreateTime)
                        .list();
        List<ProductDTO> productDTOList = products.stream()
                        .map(product -> BeanConvertUtils.convert(product, ProductDTO.class))
                        .collect(Collectors.toList());
        return Result.success(productDTOList);
    }

    /**
     * description TODO: 添加商品
     *
     * @param product
     *            商品实体
     * @return 操作结果
     */
    @Override
    public Result add(Product product) {
        if (product.getProductName() == null || product.getPrice() == null) {
            throw new ServiceException("商品名称和价格不能为空");
        }
        product.setStatus(1);
        if (product.getNum() == null) {
            product.setNum(0L);
        }
        save(product);
        Product saved = getById(product.getId());
        if (saved != null) {
            syncProductIntoHotZset(saved);
        }
        return Result.success("添加成功");
    }

    /**
     * description TODO: 更新商品
     *
     * @param product
     *            商品实体
     * @return 操作结果
     */
    @Override
    public Result update(Product product) {
        if (product.getId() == null) {
            throw new ServiceException("商品ID不能为空");
        }
        Product existProduct = getById(product.getId());
        if (existProduct == null) {
            throw new ServiceException("商品不存在");
        }
        updateById(product);
        String key = RedisConstant.PRODUCT_KEY + product.getId();
        redisUtil.delete(key);
        Product fresh = getById(product.getId());
        syncProductIntoHotZset(fresh);
        return Result.success("更新成功");
    }

    /**
     * description TODO: 下架商品
     *
     * @param id
     *            商品ID
     * @return 操作结果
     */
    @Override
    public Result offline(Long id) {
        Product product = getById(id);
        if (product == null) {
            throw new ServiceException("商品不存在");
        }
        product.setStatus(0);
        updateById(product);
        String key = RedisConstant.PRODUCT_KEY + id;
        redisUtil.delete(key);
        syncProductIntoHotZset(getById(id));
        return Result.success("下架成功");
    }

    /**
     * description TODO: Feign调用：根据ID查询商品
     *
     * @param id
     *            商品ID
     * @return 商品DTO
     */
    @Override
    public Result getByIdFeign(Long id) {
        String pressKey=RedisConstant.PRODUCT_KEY + id;
        String lockKey=RedisConstant.LOCK_KEY + pressKey;
        ProductDTO productDTO = null;
        try{
            for(int i=0;i< GlobalConstant.MAX_COUNT;i++){
                if(redisUtil.hasKey(pressKey)){
                    productDTO = BeanConvertUtils.convert(redisUtil.get(pressKey), ProductDTO.class);
                    return Result.success(productDTO);
                }
                if(!redissonUtil.tryLock(lockKey, 0, TimeUnit.SECONDS)){
                    log.info("抢锁失败，重试次数={}", i+1);
                    Long waitTime= ExponentialBackoffUtil.calculateWaitTime(i+1);
                    Thread.sleep(waitTime);
                    log.info("等待时间={}", waitTime);
                    continue;
                }
                log.info("抢锁成功,正在预热商品信息");
                Product product = lambdaQuery().eq(Product::getId, id).one();
                if (product == null) {
                    return Result.error("商品不存在");
                }
                // 与 getByIdWithCache 一致：缓存 ProductDTO。Product 含 LocalDateTime，当前 Redis
                // ObjectMapper 未注册 JavaTimeModule，直接存实体会序列化失败，原 catch 又误报为「商品不存在」。
                productDTO = BeanConvertUtils.convert(product, ProductDTO.class);
                long expire = RedisConstant.EXPIRE + random.nextInt(5);
                redisUtil.set(pressKey, productDTO, expire, TimeUnit.MINUTES);
                return Result.success(productDTO);

            }
        } catch (Exception e) {
            log.error("Feign 查询商品异常, id={}", id, e);
            throw new ServiceException("商品查询失败，请稍后重试");
        }finally {
            redissonUtil.unlock(lockKey);
        }
        return Result.error("商品查询失败");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Result applySalesDeltasForConfirmOrder(List<ProductSalesDelta> lines) {
        if (lines == null || lines.isEmpty()) {
            return Result.success("无销量变更");
        }
        Map<Long, Integer> merged = new LinkedHashMap<>();
        for (ProductSalesDelta d : lines) {
            if (d.getProductId() == null) {
                continue;
            }
            int n = d.getNum() != null ? d.getNum() : 0;
            if (n <= 0) {
                continue;
            }
            merged.merge(d.getProductId(), n, Integer::sum);
        }
        for (Map.Entry<Long, Integer> e : merged.entrySet()) {
            int rows = getBaseMapper().incrementNum(e.getKey(), e.getValue());
            if (rows < 1) {
                log.warn("销量累加无影响, productId={} delta={}", e.getKey(), e.getValue());
            }
            Product p = getById(e.getKey());
            if (p != null) {
                syncProductIntoHotZset(p);
                redisUtil.delete(RedisConstant.PRODUCT_KEY + e.getKey());
            }
        }
        return Result.success("销量已更新");
    }
}
