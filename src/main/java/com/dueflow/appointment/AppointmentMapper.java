package com.dueflow.appointment;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AppointmentMapper extends BaseMapper<Appointment> {

    @Update("UPDATE appointments SET status='REMINDED' WHERE id=#{id} AND status='BOOKED'")
    int remindIfBooked(@Param("id") Long id);
}
