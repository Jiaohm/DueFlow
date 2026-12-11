package com.dueflow;

import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication         // 扫描 com.dueflow 包下所有 @Component/@Service/@RestController
@EnableScheduling                // 这里默认是单线程的,启动一个后台线程，准备跑 @Scheduled 方法
@ConfigurationPropertiesScan     //把 yml 的 dueflow.* 绑到 DemoProperties
@MapperScan(basePackages = "com.dueflow", annotationClass = Mapper.class)  // 找到所有 @Mapper 接口，用 MyBatis 生成实现类
public class DueFlowApplication {

    public static void main(String[] args) {
        SpringApplication.run(DueFlowApplication.class, args);
    }
}
