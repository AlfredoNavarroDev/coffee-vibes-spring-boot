package com.alfredontdev.coffeevibes;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class CoffeeVibesBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(CoffeeVibesBackendApplication.class, args);
	}

}
