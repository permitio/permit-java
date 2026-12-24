@file:JvmName("App")

package example

import com.sun.net.httpserver.HttpServer
import io.permit.client.Permit
import io.permit.client.Resource
import io.permit.client.User
import java.net.InetAddress
import java.net.InetSocketAddress

/** Checks a permission from Kotlin, against a local stand-in for the PDP. */
fun main() {
    val pdp = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
    pdp.createContext("/") { exchange ->
        exchange.requestBody.readAllBytes()
        val body = "{\"allow\":true}".toByteArray()
        exchange.sendResponseHeaders(200, body.size.toLong())
        exchange.responseBody.write(body)
        exchange.close()
    }
    pdp.start()
    try {
        val url = "http://127.0.0.1:${pdp.address.port}"
        Permit.builder().apiKey("example-example").pdpUrl(url).build().use { permit ->
            check(permit.check(User.of("alice"), "read", Resource.of("document", "report"))) {
                "The check was denied"
            }
        }
        println("Checked a permission from Kotlin ${KotlinVersion.CURRENT}")
    } finally {
        pdp.stop(0)
    }
}
