package br.ufrn.dpb.orchestrator.client;

import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.http.ContentStreamProvider;
import software.amazon.awssdk.http.SdkHttpMethod;
import software.amazon.awssdk.http.SdkHttpRequest;
import software.amazon.awssdk.http.auth.aws.signer.AwsV4HttpSigner;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;

// SigV4 para a URL do Lambda com AWS_IAM: so quem tem o papel da instancia EC2 consegue validar cartao
public class LambdaSigner {
    private final AwsV4HttpSigner signer = AwsV4HttpSigner.create();
    private final AwsCredentialsProvider credentials;
    private final String region;

    public LambdaSigner(AwsCredentialsProvider credentials, String region) {
        this.credentials = credentials;
        this.region = region;
    }

    public Map<String, String> headers(URI uri, byte[] body) {
        SdkHttpRequest request = SdkHttpRequest.builder().method(SdkHttpMethod.POST).uri(uri).build();
        Map<String, String> headers = new HashMap<>();
        signer.sign(r -> r.identity(credentials.resolveCredentials())
                .request(request)
                .payload(ContentStreamProvider.fromByteArray(body))
                .putProperty(AwsV4HttpSigner.SERVICE_SIGNING_NAME, "lambda")
                .putProperty(AwsV4HttpSigner.REGION_NAME, region))
            .request().headers().forEach((name, values) -> headers.put(name, values.getFirst()));
        // o WebClient poe o Host da propria URL, igual ao assinado
        headers.remove("Host");
        return headers;
    }
}
