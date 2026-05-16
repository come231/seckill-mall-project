package com.seckill.notice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.seckill.notice.entity.Notice;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface NoticeMapper extends BaseMapper<Notice> {
}