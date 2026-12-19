package com.weave.file;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

@SpringBootApplication
@EnableDiscoveryClient
public class FileMainApplication {
    public static void main(String[] args) {
        SpringApplication.run(FileMainApplication.class, args);
    }
}
