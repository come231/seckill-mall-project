package com.seckill.product.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.seckill.common.core.Result;
import com.seckill.product.entity.ProductCategory;

/**
 * 商品分类服务接口
 * 定义商品分类相关的业务操作
 *
 * @author 杨
 * @version 1.0
 * @date 2026/4/20
 * @description TODO: 商品分类业务接口
 */
public interface ProductCategoryService extends IService<ProductCategory> {

    /**
     * description TODO: 获取所有分类
     *
     * @return 分类列表
     */
    Result getAllCategories();

    /**
     * description TODO: 获取分类名称列表
     *
     * @return 分类名称列表
     */
    Result getCategoryNames();
}
