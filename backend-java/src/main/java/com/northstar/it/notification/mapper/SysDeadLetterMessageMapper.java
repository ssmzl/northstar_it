package com.northstar.it.notification.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.northstar.it.notification.entity.SysDeadLetterMessage;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface SysDeadLetterMessageMapper extends BaseMapper<SysDeadLetterMessage> {
}
