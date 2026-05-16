package com.seckill.product.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.seckill.common.core.Result;
import com.seckill.product.entity.ProductCategory;
import com.seckill.product.mapper.ProductCategoryMapper;
import com.seckill.product.service.ProductCategoryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 商品分类服务实现类
 * 处理商品分类查询业务
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 商品分类业务实现类
 */
@Slf4j
@Service
public class ProductCategoryServiceImpl extends ServiceImpl<ProductCategoryMapper, ProductCategory>
                implements
                    ProductCategoryService {

    /**
     * description TODO: 获取所有分类
     *
     * @return 分类列表
     */
    @Override
    public Result getAllCategories() {
        List<ProductCategory> categories = lambdaQuery().eq(ProductCategory::getStatus, 1)
                        .orderByAsc(ProductCategory::getSort).list();
        return Result.success(categories);
    }

    /**
     * description TODO: 获取分类名称列表
     *
     * @return 分类名称列表
     */
    @Override
    public Result getCategoryNames() {
        List<ProductCategory> categories = lambdaQuery().eq(ProductCategory::getStatus, 1)
                        .orderByAsc(ProductCategory::getSort).list();
        List<String> categoryNames = categories.stream().map(ProductCategory::getCategoryName)
                        .collect(Collectors.toList());
        return Result.success(categoryNames);
    }
}
