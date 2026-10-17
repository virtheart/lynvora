package com.virtheart.lynvora;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class LynvoraApplication {

    public static void main(String[] args) {
        SpringApplication.run(LynvoraApplication.class, args);
    }

}
