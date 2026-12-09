package in.ashakiran.common;

import java.time.Duration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Builds a RestClient for /internal/** calls to another service, with short timeouts. */
public final class InternalClient {
  private InternalClient() {}

  public static RestClient create(String baseUrl, String internalToken) {
    SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
    f.setConnectTimeout(Duration.ofSeconds(3));
    f.setReadTimeout(Duration.ofSeconds(5));
    return RestClient.builder()
        .baseUrl(baseUrl)
        .requestFactory(f)
        .defaultHeader(InternalTokenFilter.HEADER, internalToken)
        .build();
  }
}
