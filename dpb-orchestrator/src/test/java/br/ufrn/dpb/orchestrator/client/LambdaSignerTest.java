package br.ufrn.dpb.orchestrator.client;

import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LambdaSignerTest {
    @Test
    void assinaParaOServicoLambdaNaRegiaoSemMandarHost() {
        LambdaSigner signer = new LambdaSigner(StaticCredentialsProvider.create(AwsBasicCredentials.create("AKIDEXEMPLO", "segredo-de-teste")), "us-east-1");
        Map<String, String> headers = signer.headers(URI.create("https://abc.lambda-url.us-east-1.on.aws/validate"),
            "{}".getBytes(StandardCharsets.UTF_8));
        String auth = headers.get("Authorization");
        assertTrue(auth.startsWith("AWS4-HMAC-SHA256 Credential=AKIDEXEMPLO/"), auth);
        assertTrue(auth.contains("/us-east-1/lambda/aws4_request"), auth);
        assertTrue(auth.contains("SignedHeaders=host;x-amz-"), auth);
        assertTrue(headers.containsKey("X-Amz-Date"));
        assertFalse(headers.containsKey("Host"));
    }
}
