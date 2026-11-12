package br.ufrn.dpb.validation;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.YearMonth;
import java.util.function.Function;

/**
 * dpb-validation-function: a validacao do pagamento como Spring Cloud Function.
 * Na AWS roda no Lambda (handler FunctionInvoker); local, o function-web expoe POST /validate.
 */
@SpringBootApplication
public class ValidationApplication {
    public static void main(String[] args) {
        SpringApplication.run(ValidationApplication.class, args);
    }

    @Bean
    public Function<PaymentRequest, ValidationResult> validate() {
        return request -> PaymentValidator.validate(request, YearMonth.now());
    }
}
