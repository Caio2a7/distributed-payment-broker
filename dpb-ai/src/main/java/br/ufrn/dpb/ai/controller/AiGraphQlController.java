package br.ufrn.dpb.ai.controller;

import br.ufrn.dpb.ai.dto.RiskAssessment;
import br.ufrn.dpb.ai.dto.RiskInput;
import br.ufrn.dpb.ai.service.AssistantService;
import br.ufrn.dpb.ai.service.RiskService;

import graphql.GraphQLError;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.GraphQlExceptionHandler;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.stereotype.Controller;

@Controller
public class AiGraphQlController {
    private final RiskService riskService;
    private final AssistantService assistantService;

    public AiGraphQlController(RiskService riskService, AssistantService assistantService) {
        this.riskService = riskService;
        this.assistantService = assistantService;
    }

    @QueryMapping
    public RiskAssessment riskAssessment(@Argument RiskInput input) {
        return riskService.assess(input);
    }

    @MutationMapping
    public String chat(@Argument String merchantId, @Argument String message) {
        if (!merchantId.matches("\\d{15}") || message.isBlank() || message.length() > 2000) {
            throw new IllegalArgumentException("merchantId deve ter 15 digitos e message ate 2000 caracteres");
        }
        return assistantService.chat(merchantId, message);
    }

    @GraphQlExceptionHandler
    public GraphQLError badRequest(IllegalArgumentException e) {
        return GraphQLError.newError().errorType(ErrorType.BAD_REQUEST).message(e.getMessage()).build();
    }
}
