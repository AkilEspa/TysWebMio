package edu.uclm.esi.tysweb.beusu;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@EnableAsync
public class BeusuApplication {

	public static void main(String[] args) {
		SpringApplication.run(BeusuApplication.class, args);
	}

}
