package com.venueflow;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class VenueFlowApplication {

    public static void main(String[] args) {
        SpringApplication.run(VenueFlowApplication.class, args);
    }
}
