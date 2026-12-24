package io.permit.sdk;

import java.util.ArrayList;

/** The {@code PermitConfig} class represents the configuration for the Permit SDK. */
public class PermitConfig {
    // main config vars
    private final String token;
    private final String pdp;
    private final String opa;
    private final String apiUrl;
    private final Boolean debugMode;
    private final Boolean proxyFactsViaPdp;
    private final Integer factsSyncTimeout;
    private final FactsSyncTimeoutPolicy factsSyncTimeoutPolicy;

    // logger config
    private final String logLevel;
    private final String logLabel;
    private final Boolean logAsJson;

    // auto mapping config
    private final Boolean autoMappingEnable;
    private final ArrayList<String> autoMappingIgnoredUrlPrefixes;
    private final Boolean autoMappingReviewMode;

    // multi tenancy config
    private final String defaultTenant;
    private final Boolean useDefaultTenantIfEmpty;
    private PermitContext context;
    public final String version;
    private static final String defaultVersion = "unknown";

    private static String normalizeBaseUrl(String value) {
        if (value == null) {
            return null;
        }
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(0, end);
    }

    private PermitConfig(Builder builder) {
        this.token = builder.token;
        this.pdp = normalizeBaseUrl(builder.pdp);
        this.opa = normalizeBaseUrl(builder.opa);
        this.apiUrl = normalizeBaseUrl(builder.apiUrl);
        this.debugMode = builder.debugMode;
        this.logLevel = builder.logLevel;
        this.logLabel = builder.logLabel;
        this.logAsJson = builder.logAsJson;
        this.autoMappingEnable = builder.autoMappingEnable;
        this.autoMappingIgnoredUrlPrefixes = builder.autoMappingIgnoredUrlPrefixes;
        this.autoMappingReviewMode = builder.autoMappingReviewMode;
        this.defaultTenant = builder.defaultTenant;
        this.useDefaultTenantIfEmpty = builder.useDefaultTenantIfEmpty;
        this.context = builder.context;
        this.proxyFactsViaPdp = builder.proxyFactsViaPdp;
        this.factsSyncTimeout = builder.factsSyncTimeout;
        this.factsSyncTimeoutPolicy = builder.factsSyncTimeoutPolicy;
        String runtimeVersion = Permit.class.getPackage().getImplementationVersion();
        this.version = (runtimeVersion == null) ? defaultVersion : runtimeVersion;
    }

    /**
     * Returns the API Key (token) used to authenticate against the Permit API.
     *
     * @return The API Key (token).
     */
    public String getToken() {
        return token;
    }

    /**
     * Returns the configured URL of the Permit REST API. Unless you are an enterprise Permit user,
     * it's unlikely you need to change the default (api.permit.io).
     *
     * @return The URL of the Permit REST API.
     */
    public String getApiUrl() {
        return apiUrl;
    }

    /**
     * Returns the URL of the Policy Decision Point (PDP) used to evaluate authorization queries
     * (i.e: permission checks).
     *
     * @return The PDP URL.
     */
    public String getPdpAddress() {
        return pdp;
    }

    /**
     * Returns the URL of the OPA Inside Policy Decision Point (PDP) used to evaluate authorization
     * queries (i.e: permission checks).
     *
     * @return The OPA URL.
     * @deprecated Removed in 3.0. Use {@link io.permit.sdk.Permit#getUserPermissions}, which asks
     *     the PDP.
     */
    @Deprecated
    public String getOpaAddress() {
        return opa;
    }

    /**
     * Returns whether the Permit SDK is in debug mode.
     *
     * @return {@code true} if debug mode is enabled, {@code false} otherwise.
     */
    public Boolean isDebugMode() {
        return debugMode;
    }

    /**
     * Returns whether the facts via the PDP API instead of using the default Permit REST API
     *
     * @return {@code true} if proxying facts via the PDP is enabled, {@code false} otherwise.
     */
    public Boolean isProxyFactsViaPdp() {
        return proxyFactsViaPdp;
    }

    /**
     * Returns the timeout for facts synchronization.
     *
     * @return The facts synchronization timeout.
     */
    public Integer getFactsSyncTimeout() {
        return factsSyncTimeout;
    }

    /**
     * Returns the timeout policy for facts synchronization. When proxy_facts_via_pdp is enabled,
     * this determines what happens when the facts synchronization timeout is reached. Values can
     * be: * IGNORE - Respond immediately when data update did not apply within the timeout period *
     * FAIL - Respond with 424 status code when data update did not apply within the timeout period
     *
     * @return The facts synchronization timeout policy, or null if not set.
     */
    public FactsSyncTimeoutPolicy getFactsSyncTimeoutPolicy() {
        return factsSyncTimeoutPolicy;
    }

    /**
     * Returns the log level configured for the Permit SDK Logger.
     *
     * @return The log level.
     * @deprecated Removed in 3.0. The SDK does not read this setting. Configure the SLF4J provider
     *     of your application.
     */
    @Deprecated
    public String getLogLevel() {
        return logLevel;
    }

    /**
     * Returns the label configured for logs emitted by the Permit SDK Logger.
     *
     * @return The log label.
     * @deprecated Removed in 3.0. The SDK does not read this setting. Configure the SLF4J provider
     *     of your application.
     */
    @Deprecated
    public String getLogLabel() {
        return logLabel;
    }

    /**
     * Returns whether the log output should be in JSON format.
     *
     * @return {@code true} if log output should be in JSON format, {@code false} otherwise.
     * @deprecated Removed in 3.0. The SDK does not read this setting. Configure the SLF4J provider
     *     of your application.
     */
    @Deprecated
    public Boolean shouldLogAsJson() {
        return logAsJson;
    }

    /**
     * Returns whether auto mapping of urls to resources is enabled in the Permit configuration.
     *
     * @return {@code true} if auto-mapping is enabled, {@code false} otherwise.
     * @deprecated Removed in 3.0. The SDK does not read this setting, and it has no replacement.
     */
    @Deprecated
    public Boolean isAutoMappingEnabled() {
        return autoMappingEnable;
    }

    /**
     * Returns the list of URL prefixes to be ignored during auto-mapping.
     *
     * @return The list of ignored URL prefixes.
     * @deprecated Removed in 3.0. The SDK does not read this setting, and it has no replacement.
     */
    @Deprecated
    public ArrayList<String> getAutoMappingIgnoredUrlPrefixes() {
        return autoMappingIgnoredUrlPrefixes;
    }

    /**
     * Returns whether auto-mapping is in review mode in the Permit configuration.
     *
     * @return {@code true} if auto-mapping is in review mode, {@code false} otherwise.
     * @deprecated Removed in 3.0. The SDK does not read this setting, and it has no replacement.
     */
    @Deprecated
    public Boolean getAutoMappingReviewMode() {
        return autoMappingReviewMode;
    }

    /**
     * Returns the key of the default tenant used for permission checks if a tenant is not specified
     * (or known) for the resource provided to permit.check().
     *
     * @return The key of the tenant configured as the default tenant.
     */
    public String getDefaultTenant() {
        return defaultTenant;
    }

    /**
     * Returns whether the default tenant should be used if the resource tenant is not specified.
     *
     * @return {@code true} if the default tenant should be used as fallback, {@code false}
     *     otherwise.
     */
    public Boolean shouldUseDefaultTenantIfEmpty() {
        return useDefaultTenantIfEmpty;
    }

    /**
     * Returns the scope in which API objects are referenced for the SDK API methods. A scope can
     * be: the entire workspace, a specific project, or a specific environment. Most API methods
     * require an environment scope (e.g: in order to create a role you need to know in which
     * environment to place it), but some methods can work in higher scopes (for example: creating a
     * project can be done with a workspace-level scope).
     *
     * @return The default context for permission checks.
     */
    public PermitContext getContext() {
        return context;
    }

    /**
     * Sets the scope context for the API key used by the SDK.
     *
     * <p>You can only set a scope that is larger than the one granted by the API key. E.g: if the
     * API key is a project-level API key - you can select an org-level scope or a project-level
     * scope (because both are known from the API key), but you cannot set an environment-level
     * scope.
     *
     * @param context The Permit context to be set.
     * @deprecated Removed in 3.0. Its replacement, {@code permit.withScope(project, environment)},
     *     returns a client for another scope. In 2.x, build a client for each scope with {@link
     *     Builder#withContext}.
     */
    @Deprecated
    public void setContext(PermitContext context) {
        this.context = context;
    }

    /**
     * The {@code Builder} class provides a builder interface for constructing {@code PermitConfig}
     * objects.
     */
    public static class Builder {
        // main config vars
        private String token;
        private String pdp = "http://localhost:7766";
        private String opa = "http://localhost:8181";
        private String apiUrl = "https://api.permit.io";
        private Boolean debugMode = false;
        private Boolean proxyFactsViaPdp = false;
        private Integer factsSyncTimeout = null;
        private FactsSyncTimeoutPolicy factsSyncTimeoutPolicy = null;

        // logger config
        private String logLevel = "info";
        private String logLabel = "PermitSDK";
        private Boolean logAsJson = false;

        // auto mapping config
        private Boolean autoMappingEnable = false;
        private ArrayList<String> autoMappingIgnoredUrlPrefixes = new ArrayList<String>();
        private Boolean autoMappingReviewMode = false;

        // multi tenancy config
        private String defaultTenant = "default";
        private Boolean useDefaultTenantIfEmpty = true;

        private PermitContext context;

        /**
         * Constructs a new instance of the {@code Builder} class with the specified token (API
         * Key).
         *
         * @param token The token (API Key) for the Permit configuration.
         */
        public Builder(String token) {
            this.token = token;
            this.context = (new PermitContext.Builder()).build();
        }

        /**
         * Configures the Policy Decision Point (PDP) address.
         *
         * @param pdp The PDP address to be set.
         * @return The updated {@code Builder} object.
         */
        public Builder withPdpAddress(String pdp) {
            this.pdp = pdp;
            return this;
        }

        /**
         * Configures the Policy Decision Point (PDP) address.
         *
         * @param opa The PDP address to be set.
         * @return The updated {@code Builder} object.
         * @deprecated Removed in 3.0. Use {@link io.permit.sdk.Permit#getUserPermissions}, which
         *     asks the PDP.
         */
        @Deprecated
        public Builder withOpaAddress(String opa) {
            this.opa = opa;
            return this;
        }

        /**
         * Configures the URL of the Permit REST API.
         *
         * @param apiUrl The API URL to be set.
         * @return The updated {@code Builder} object.
         */
        public Builder withApiUrl(String apiUrl) {
            this.apiUrl = apiUrl;
            return this;
        }

        /**
         * Configures whether the SDK should run in debug mode.
         *
         * @param debugMode The debug mode to be set.
         * @return The updated {@code Builder} object.
         */
        public Builder withDebugMode(Boolean debugMode) {
            this.debugMode = debugMode;
            return this;
        }

        /**
         * Configures whether the SDK should proxy facts via the PDP API instead of using the
         * default Permit REST API.
         *
         * @param proxyFactsViaPdp The proxy facts via PDP mode to be set.
         * @return The updated {@code Builder} object.
         */
        public Builder withProxyFactsViaPdp(Boolean proxyFactsViaPdp) {
            this.proxyFactsViaPdp = proxyFactsViaPdp;
            return this;
        }

        /**
         * Configures the timeout for facts synchronization.
         *
         * @param factsSyncTimeout The facts synchronization timeout to be set.
         * @return The updated {@code Builder} object.
         */
        public Builder withFactsSyncTimeout(Integer factsSyncTimeout) {
            this.factsSyncTimeout = factsSyncTimeout;
            return this;
        }

        /**
         * Sets the timeout policy for facts synchronization. This determines what happens when the
         * facts synchronization timeout is reached.
         *
         * @param factsSyncTimeoutPolicy The facts synchronization timeout policy to be set. Must be
         *     "ignore" or "fail".
         * @return This Builder instance.
         * @throws IllegalArgumentException If the policy value is not "ignore" or "fail".
         */
        public Builder withFactsSyncTimeoutPolicy(String factsSyncTimeoutPolicy) {
            if (factsSyncTimeoutPolicy == null) {
                this.factsSyncTimeoutPolicy = null;
            } else {
                try {
                    this.factsSyncTimeoutPolicy =
                            FactsSyncTimeoutPolicy.fromString(factsSyncTimeoutPolicy);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException(
                            "factsSyncTimeoutPolicy must be either 'ignore' or 'fail'", e);
                }
            }
            return this;
        }

        /**
         * Sets the timeout policy for facts synchronization. This determines what happens when the
         * facts synchronization timeout is reached.
         *
         * @param policy The facts synchronization timeout policy to be set.
         * @return This Builder instance.
         */
        public Builder withFactsSyncTimeoutPolicy(FactsSyncTimeoutPolicy policy) {
            this.factsSyncTimeoutPolicy = policy;
            return this;
        }

        /**
         * Sets the log level configured for the Permit SDK Logger.
         *
         * @param logLevel The log level to be set.
         * @return The updated {@code Builder} object.
         * @deprecated Removed in 3.0. The SDK does not read this setting. Configure the SLF4J
         *     provider of your application.
         */
        @Deprecated
        public Builder withLogLevel(String logLevel) {
            this.logLevel = logLevel;
            return this;
        }

        /**
         * Sets the label configured for logs emitted by the Permit SDK Logger.
         *
         * @param logLabel The logger label to be set.
         * @return The updated {@code Builder} object.
         * @deprecated Removed in 3.0. The SDK does not read this setting. Configure the SLF4J
         *     provider of your application.
         */
        @Deprecated
        public Builder withLogLabel(String logLabel) {
            this.logLabel = logLabel;
            return this;
        }

        /**
         * Sets whether the SDK log output should be in JSON format.
         *
         * @param logAsJson {@code true} if log output should be in JSON format, {@code false}
         *     otherwise.
         * @return The updated {@code Builder} object.
         * @deprecated Removed in 3.0. The SDK does not read this setting. Configure the SLF4J
         *     provider of your application.
         */
        @Deprecated
        public Builder withLogAsJson(Boolean logAsJson) {
            this.logAsJson = logAsJson;
            return this;
        }

        /**
         * Returns whether auto mapping of urls to resources is enabled in the Permit configuration.
         *
         * @param autoMappingEnable {@code true} if auto-mapping is enabled, {@code false}
         *     otherwise.
         * @return The updated {@code Builder} object.
         * @deprecated Removed in 3.0. The SDK does not read this setting, and it has no
         *     replacement.
         */
        @Deprecated
        public Builder withAutoMappingEnable(Boolean autoMappingEnable) {
            this.autoMappingEnable = autoMappingEnable;
            return this;
        }

        /**
         * Sets the list of URL prefixes to be ignored during auto-mapping.
         *
         * @param autoMappingIgnoredUrlPrefixes The list of ignored URL prefixes to be set.
         * @return The updated {@code Builder} object.
         * @deprecated Removed in 3.0. The SDK does not read this setting, and it has no
         *     replacement.
         */
        @Deprecated
        public Builder withAutoMappingIgnoredUrlPrefixes(
                ArrayList<String> autoMappingIgnoredUrlPrefixes) {
            this.autoMappingIgnoredUrlPrefixes = autoMappingIgnoredUrlPrefixes;
            return this;
        }

        /**
         * Sets whether auto URL mapping is in review mode.
         *
         * @param autoMappingReviewMode {@code true} if auto-mapping is in review mode, {@code
         *     false} otherwise.
         * @return The updated {@code Builder} object.
         * @deprecated Removed in 3.0. The SDK does not read this setting, and it has no
         *     replacement.
         */
        @Deprecated
        public Builder withAutoMappingReviewMode(Boolean autoMappingReviewMode) {
            this.autoMappingReviewMode = autoMappingReviewMode;
            return this;
        }

        /**
         * Sets the default tenant that will be used as fallback for permission checks.
         *
         * @param defaultTenant The default tenant to be set.
         * @return The updated {@code Builder} object.
         */
        public Builder withDefaultTenant(String defaultTenant) {
            this.defaultTenant = defaultTenant;
            return this;
        }

        /**
         * Sets whether the default tenant should be used if a tenant is not specified for the
         * permission check resource parameter.
         *
         * @param useDefaultTenantIfEmpty {@code true} if the default tenant should be used if no
         *     tenant was specified, {@code false} otherwise.
         * @return The updated {@code Builder} object.
         */
        public Builder withUseDefaultTenantIfEmpty(Boolean useDefaultTenantIfEmpty) {
            this.useDefaultTenantIfEmpty = useDefaultTenantIfEmpty;
            return this;
        }

        /**
         * Sets the scope context for the API key used by the SDK.
         *
         * <p>You can only set a scope that is larger than the one granted by the API key. E.g: if
         * the API key is a project-level API key - you can select an org-level scope or a
         * project-level scope (because both are known from the API key), but you cannot set an
         * environment-level scope.
         *
         * @param context The Permit context to be set.
         * @return The updated {@code Builder} object.
         */
        public Builder withContext(PermitContext context) {
            this.context = context;
            return this;
        }

        /**
         * builds a PermitConfig instance from the builder configuration.
         *
         * @return The instance of the {@code PermitConfig} object.
         */
        public PermitConfig build() {
            PermitConfig config = new PermitConfig(this);
            return config;
        }
    }
}
