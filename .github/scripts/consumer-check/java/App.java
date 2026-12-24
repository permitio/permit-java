package example;

import com.sun.net.httpserver.HttpServer;

import io.permit.client.Permit;
import io.permit.client.Resource;
import io.permit.client.User;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/** Checks a permission against a local stand-in for the PDP. */
public final class App {
    public static void main(String[] args) throws Exception {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        HttpServer pdp = HttpServer.create(new InetSocketAddress(loopback, 0), 0);
        pdp.createContext(
                "/",
                exchange -> {
                    exchange.getRequestBody().readAllBytes();
                    byte[] body = "{\"allow\":true}".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                    exchange.close();
                });
        pdp.start();
        String url = "http://127.0.0.1:" + pdp.getAddress().getPort();
        try (Permit permit = Permit.builder().apiKey("example-example").pdpUrl(url).build()) {
            if (!permit.check(User.of("alice"), "read", Resource.of("document", "report"))) {
                throw new IllegalStateException("The check was denied");
            }
            String path = Permit.class.getModule().isNamed() ? "module path" : "class path";
            System.out.println("Checked a permission from the " + path);
        } finally {
            pdp.stop(0);
        }
    }
}
