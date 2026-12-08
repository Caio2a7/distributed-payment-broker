package br.ufrn.dpb.validation;

import br.ufrn.dpb.validation.dto.PaymentRequest;
import br.ufrn.dpb.validation.dto.ValidationResult;
import br.ufrn.dpb.validation.service.PaymentValidator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.function.Function;

@SpringBootApplication
public class ValidationApplication {
    public static void main(String[] args) {
        SpringApplication.run(ValidationApplication.class, args);
    }

    @Bean
    public Function<PaymentRequest, ValidationResult> validate() {
        // mes no fuso do Brasil: em UTC o cartao venceria 3 h antes no ultimo dia do mes
        ZoneId brasil = ZoneId.of("America/Sao_Paulo");
        return request -> PaymentValidator.validate(request, YearMonth.now(brasil));
    }
}
