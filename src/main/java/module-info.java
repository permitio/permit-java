/** The Java client for Permit.io. Start with {@link io.permit.client.Permit}. */
module io.permit.client {
    // Permit.Builder takes an HttpClient of the application.
    requires transitive java.net.http;
    // The annotations are in public signatures, and nothing reads them when an application runs.
    requires static transitive org.jspecify;

    exports io.permit.client;
    exports io.permit.client.model;
}
