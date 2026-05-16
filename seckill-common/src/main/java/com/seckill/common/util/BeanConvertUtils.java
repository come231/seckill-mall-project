package com.seckill.common.util;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.beans.BeanUtils;

import java.util.List;
import java.util.stream.Collectors;

/**
 * @author 杨
 * @version 1.0
 * @date 2026/4/19 16:57
 * @description TODO: 将Entity转为VO
 */
public class BeanConvertUtils {
    /**
     * 单个对象转换
     * source:源对象（Entity）,targetClass:目标对象（VO）的Class类对象
     */
    public static <T> T convert(Object source, Class<T> targetClass) {
        if (source == null) {
            return null;
        }
        T target = null;
        try {
            // 获得所有包括私有的构造方法，并实例化对象
            target = targetClass.getDeclaredConstructor().newInstance();
            // 将source对象属性复制给target对象（同名属性）
            BeanUtils.copyProperties(source, target);
            return target;
        } catch (Exception e) {
            throw new RuntimeException("对象转换异常", e);
        }
    }

    /**
     * 批量对象转换
     * sourceList:源对象集合（Entity）,targetClass:目标对象（VO）的Class类对象
     */
    public static <T> List<T> convertList(List<?> sourceList, Class<T> targetClass) {
        if (sourceList == null) {
            return null;
        }
        // 批量转换
        return sourceList.stream().map(source -> convert(source, targetClass)).collect(Collectors.toList());
    }

    /**
     * mybatis-plus分页对象转换
     */
    public static <T> IPage<T> convertPage(IPage<?> source, Class<T> targetClass) {
        // 批量转换
        List<T> targetList = convertList(source.getRecords(), targetClass);
        // 创建目标分页对象
        IPage<T> targetPage = new Page<>();
        targetPage.setRecords(targetList);
        targetPage.setTotal(source.getTotal());
        targetPage.setCurrent(source.getCurrent());
        targetPage.setSize(source.getSize());
        return targetPage;
    }
}
