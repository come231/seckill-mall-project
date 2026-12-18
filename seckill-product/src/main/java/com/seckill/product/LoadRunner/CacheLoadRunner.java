package com.seckill.product.LoadRunner;

import com.seckill.common.constant.RedisConstant;
import com.seckill.common.dto.ProductDTO;
import com.seckill.common.util.BeanConvertUtils;
import com.seckill.common.util.RedisUtil;
import com.seckill.product.entity.Product;
import com.seckill.product.service.ProductService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import javax.validation.constraints.Size;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * @author 杨
 * @version 1.0
 * @date 2026/5/9 10:43
 * @description TODO: 提前缓存热点数据
 */
@Slf4j
@Component
public class CacheLoadRunner implements CommandLineRunner {
    @Resource
    private ProductService productService;
    @Resource
    private RedisUtil redisUtil;
    @Override
    public void run(String... args) throws Exception {
        String key= RedisConstant.PRODUCT_KEY;
        log.info("商品缓存预热开始...");
        // 查询所有商品,并转换为 DTO
        // ⚠ 必须用 ProductDTO 而不是 ProductVo：ProductVo 没有 status 字段，
        //   而 getByIdWithCache / getByIdFeign 直接返回缓存对象，购物车与订单服务靠
        //   status 判断上下架。缓存 VO 时 status 恒为 null，会被当成「商品已下架」。
        List<ProductDTO> lists = BeanConvertUtils.convertList(productService.list(), ProductDTO.class);

        // 缓存所有商品
        lists.forEach(productDTO -> {
            redisUtil.set(key + productDTO.getId(), productDTO, RedisConstant.EXPIRE, TimeUnit.MINUTES);
        });
        log.info("商品缓存预热结束...");
    }
}
