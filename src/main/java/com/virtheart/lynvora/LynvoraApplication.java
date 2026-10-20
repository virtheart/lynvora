package com.virtheart.lynvora;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
import java.util.TimeZone;

@SpringBootApplication
@EnableScheduling
public class LynvoraApplication {

    public static void main(String[] args) {
        // 业务时区钉死在北京时间：容器默认是 UTC，不显式设置会让 SimpleDateFormat（订单号）、
        // 定时任务的「今天」、日志时间各走各的。数据库仍存 UTC，转换只发生在 JDBC 层。
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        SpringApplication.run(LynvoraApplication.class, args);
    }

}
