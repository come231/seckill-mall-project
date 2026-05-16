package com.seckill.rpc.api.notice;

import com.seckill.common.core.Result;

/**
 * 通知服务 Dubbo 接口（原项目无 Feign，预留同步 RPC；主链路仍以 MQ 为主）。
 */
public interface NoticeRpcService {

    Result<String> ping();
}
