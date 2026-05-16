package com.seckill.gateway.controller;

import com.seckill.common.core.Result;
import com.seckill.gateway.entity.GateWayLog;
import com.seckill.gateway.service.impl.GateWayServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * @author 杨
 * @version 1.0
 * @date 2026/5/3 11:26
 * @description TODO: 类功能描述
 */

@RestController
@RequestMapping("/gateWay")
public class GateWayController {
    @Autowired
    private GateWayServiceImpl gateWayService;

    /**
     * 分页查询日志
     * @param pageSize
     * @param pageNum
     * @return
     */

    @RequestMapping("/getAll")
    public Result<?> getAll(
            @RequestParam("pageSize") Integer pageSize, @RequestParam("pageNum") Integer pageNum) {
        return gateWayService.getAll(pageSize, pageNum);
    }

    /**
     * 记录日志
     * @param gateWayLog
     * @return
     */
    @RequestMapping("/add")
    public boolean add(@RequestBody GateWayLog gateWayLog){
        return gateWayService.save(gateWayLog);
    }
    /**
     * 删除日志
     * @param id
     * @return
     */
    @RequestMapping("/delete")
    public boolean delete(@RequestParam("id") Long id){
        return gateWayService.removeById(id);
    }


}
