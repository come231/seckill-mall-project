package com.seckill.notice.rpc;

import com.seckill.common.core.Result;
import com.seckill.rpc.api.notice.NoticeRpcService;
import org.apache.dubbo.config.annotation.DubboService;

@DubboService
public class NoticeRpcServiceImpl implements NoticeRpcService {

    @Override
    public Result<String> ping() {
        return Result.success("seckill-notice");
    }
}
