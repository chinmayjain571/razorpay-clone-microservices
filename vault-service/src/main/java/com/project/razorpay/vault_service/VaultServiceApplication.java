package com.project.razorpay.vault_service;

import com.project.razorpay.common_lib.mockbank.MockBankSessionClient;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

@SpringBootApplication
@Import(MockBankSessionClient.class)
@EnableFeignClients
@EnableJpaAuditing(auditorAwareRef = "auditorAwareImpl")
public class VaultServiceApplication {

	public static void main(String[] args) {
		SpringApplication.run(VaultServiceApplication.class, args);
	}

}
