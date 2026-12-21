package com.bookmydoc;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class BookMyDocApplication {

	public static void main(String[] args) {
		SpringApplication.run(BookMyDocApplication.class, args);
	}

	@Bean
	Clock clinicClock() {
		return Clock.system(ZoneId.of("Asia/Kolkata"));
	}

}
