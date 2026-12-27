package com.crm.importapi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class ImportApiApplication {

	public static void main(String[] args) {
		SpringApplication.run(ImportApiApplication.class, args);
	}
}