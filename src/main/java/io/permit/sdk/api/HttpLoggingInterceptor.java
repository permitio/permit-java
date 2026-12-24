package io.permit.sdk.api;

import io.permit.sdk.PermitConfig;

import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;

import java.io.IOException;

/** Logs the method and status of each request in debug mode. */
public class HttpLoggingInterceptor implements Interceptor {
    private final Logger logger;
    private final PermitConfig config;

    /**
     * @deprecated Removed in 3.0. Use {@link io.permit.sdk.PermitConfig.Builder#withDebugMode} to
     *     log requests.
     */
    @Deprecated
    public HttpLoggingInterceptor(Logger logger, PermitConfig config) {
        this.logger = logger;
        this.config = config;
    }

    @NotNull
    @Override
    public Response intercept(Interceptor.Chain chain) throws IOException {
        Request request = chain.request();

        if (config.isDebugMode()) {
            logger.info("Sending Permit {} request", request.method());
        }

        Response response = chain.proceed(request);

        if (config.isDebugMode()) {
            logger.info("Permit {} request returned HTTP {}", request.method(), response.code());
        }

        return response;
    }
}
