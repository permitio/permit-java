package example;

import io.permit.client.Permit;
import io.permit.client.Resource;
import io.permit.client.User;

import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

/** Adds a header to every request, for example for a gateway in front of the PDP. */
public final class OwnHeadersExample {
    public static void main(String[] args) {
        HttpClient client = new WithHeader(HttpClient.newHttpClient(), "X-Gateway-Team", "orders");
        try (Permit permit = Permit.builder().httpClient(client).build()) {
            boolean allowed = permit.check(User.of("alice"), "read", Resource.of("document"));
            System.out.println(allowed ? "Allowed" : "Denied");
        }
    }

    /** Sends each request with one more header, and leaves the rest to another client. */
    private static final class WithHeader extends HttpClient {
        private final HttpClient client;
        private final String name;
        private final String value;

        WithHeader(HttpClient client, String name, String value) {
            this.client = client;
            this.name = name;
            this.value = value;
        }

        private HttpRequest withHeader(HttpRequest request) {
            return HttpRequest.newBuilder(request, (header, text) -> true)
                    .setHeader(name, value)
                    .build();
        }

        @Override
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler)
                throws IOException, InterruptedException {
            return client.send(withHeader(request), handler);
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request, HttpResponse.BodyHandler<T> handler) {
            return client.sendAsync(withHeader(request), handler);
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(
                HttpRequest request,
                HttpResponse.BodyHandler<T> handler,
                HttpResponse.PushPromiseHandler<T> pushHandler) {
            return client.sendAsync(withHeader(request), handler, pushHandler);
        }

        @Override
        public Optional<CookieHandler> cookieHandler() {
            return client.cookieHandler();
        }

        @Override
        public Optional<Duration> connectTimeout() {
            return client.connectTimeout();
        }

        @Override
        public Redirect followRedirects() {
            return client.followRedirects();
        }

        @Override
        public Optional<ProxySelector> proxy() {
            return client.proxy();
        }

        @Override
        public SSLContext sslContext() {
            return client.sslContext();
        }

        @Override
        public SSLParameters sslParameters() {
            return client.sslParameters();
        }

        @Override
        public Optional<Authenticator> authenticator() {
            return client.authenticator();
        }

        @Override
        public Version version() {
            return client.version();
        }

        @Override
        public Optional<Executor> executor() {
            return client.executor();
        }
    }
}
