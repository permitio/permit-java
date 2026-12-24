# The HTTP client

`io.permit.client` sends requests with the JDK's `java.net.http.HttpClient`, so it adds no HTTP
library to an application. `HttpTransport` is the only class that uses it.

## What the SDK adds

- **One time limit for the whole call.** The JDK's request timeout stops counting when the headers
  arrive, so a stalled body would never end. The SDK waits for the complete reply itself, and closes
  the connection when the time is up.
- **HTTP/1.1 for every request**, also with an `HttpClient` of the application.
  - Over HTTP/2 the JDK sends calls to one server on one connection. It fails a call above the
    server's limit of streams with "too many concurrent streams", instead of waiting. After a
    timeout it keeps the connection, so later calls time out too if the connection is dead. With
    HTTP/1.1 a timeout closes the connection, and the next call opens another.
  - By default the JDK asks a plain HTTP server to upgrade to HTTP/2. Uvicorn 0.58.0 with
    `httptools` then gives the application an empty body with status 200, and logs two warnings for
    each request. With `h11` it reads the body, and logs the warnings.
  - The cost is one connection for each call in progress. They stay open for the next calls.
- **Separate clients for the Permit API and the PDP.** The JDK looks up names and checks
  certificates on the few threads of a client, so slow connections to the API would delay checks.
  An `HttpClient` of the application is used for both.
- **A limit of 64 MiB for a successful reply.** A longer one throws `UnexpectedResponseException`.
  The SDK reads a reply completely before it returns, which can need several times its size in
  memory. Read long lists in pages.
- **A small thread pool.** The client's default executor starts a thread for each task that finds
  no idle one. With 200 callers that used about three times more CPU per call than one thread per
  processor.
- **Closing on Java 17.** `HttpClient` can be closed only from Java 21. Before that, `OwnedHttpClient`
  interrupts the client's selector thread, which closes the connections. The tests check it on 17.

## Proxies

The client uses the proxy settings of the JVM. For a proxy that asks for a password, give
`Permit.Builder.httpClient` a client with a `java.net.Authenticator`:

- It needs Java 24 or later. Before that, the JDK drops the API key from every request of a client
  with an authenticator ([JDK-8326949](https://bugs.openjdk.org/browse/JDK-8326949)), so `build()`
  throws `IllegalArgumentException`. On Java 17 to 23, use a proxy that needs no password, or
  move to Java 25.
- For `https:` URLs the JDK does not send a Basic password by default. Start the JVM with
  `-Djdk.http.auth.tunneling.disabledSchemes=` to allow it. The proxy gets the password in clear.
- Without the password, a call throws `PermitConnectionException`, which says that a proxy asked for
  one. With an `https:` URL the proxy never gets the API key. With an `http:` URL it does.

The JDK calls a `ProxySelector` on the thread of the caller, so the time limit of a call cannot end a
selector that blocks.

## A host with several addresses

The JDK client connects only to the first address of a host name. If nothing accepts connections
there, a call fails, also when another address of the name works. The SDK's retries usually get the
same address, because the JVM keeps a lookup for 30 seconds by default. OkHttp, which 2.x uses, tries
the other addresses too.

Give the PDP a name with one stable address: that of a load balancer or, in Kubernetes, of a Service
with a cluster IP and not a headless one. For a PDP on the same machine that listens on only one of
`127.0.0.1` and `::1`, set `pdpUrl` to that address instead of `localhost`, such as
`http://[::1]:7766`.

If an address does not answer at all, the first attempt uses the whole time limit, so the call is not
sent again. Give `Permit.Builder.httpClient` a client with a `connectTimeout` to end such an attempt
sooner.

## Closing

`Permit.withScope` and `Permit.withTimeout` return a view: a client with the connections, threads and
API key of the client that it came from.

| Closed | Its own calls | Calls of its views | Connections |
| --- | --- | --- | --- |
| The client from `build()` | End | End | Closed, unless the application supplied the `HttpClient` |
| A view | End | Go on | Stay open |

A view of a view belongs to the client from `build()`, so closing the view in between does not end
it. A call that a close ends throws `PermitConnectionException`. A later call throws
`IllegalStateException`.

The views made with `withTimeout` share one lookup of the API key's scope. If the client whose call
sends the lookup is closed, the calls that wait for it send another one. They also do that if the
call with the lookup has too little time left to try again after a failure, and they have enough.

## Requests that the JDK resends

These are below the SDK's own retries, and within the same time limit:

| Case | Requests for each SDK attempt |
| --- | --- |
| GET, and the connection closes without a reply | 2 |
| Any other method, and the connection closes without a reply | 1 |
| The connection could not be opened | 2 connection attempts, no request |

A GET to a server that always drops the connection is therefore sent 8 times. A DELETE, most PUTs, a
role assignment, a new relationship tuple, a decision and a refresh of PDP data are sent 4 times.
These are sent once: every other POST and PATCH, `joinGroup`, and approving, denying or cancelling
an access request or operation approval.

The setting `jdk.httpclient.enableAllMethodRetry`, a system property or a line in the JDK's
`conf/net.properties`, would make the JDK resend these too. The SDK then gives them a body that
refuses a second request, also if it is empty. With that setting and a proxy that asks for a
password, a call that is sent only once fails on an `http:` URL, because the JDK would have to send
it again after the 407.

## Load comparison with OkHttp

Run it with `./gradlew loadTest`, and with `-PtestJava=17` for Java 17. Each caller sends 300 checks,
one after the other, to a server in another process that takes 5 ms for each. No call is retried. A
scenario opens at most 2500 connections, and the run waits or stops when many local ports are in
`TIME_WAIT`, because a shortage of ports would spoil the numbers.

The OkHttp numbers were measured once, while the SDK still depended on OkHttp. The load test now
measures only the SDK, so it cannot repeat them.

Measured on 2026-12-22 on an Apple M4 Max with 14 processors and 36 GB, macOS 27.2.1, with OkHttp
5.5.1. Other work was running, with a load average of 24 to 48, so each cell is the range of three
rounds. Compare the two clients, and do not read the numbers as limits. The first round includes JIT
compilation, which gives the highest CPU numbers.

| Java, callers | Client | Calls/s | p50 ms | p99 ms | CPU per call, us |
| --- | --- | --- | --- | --- | --- |
| 25, 20 platform threads | SDK | 2461-3026 | 6.3-7.2 | 9-21 | 141-349 |
| | OkHttp | 2839-2939 | 6.5-6.9 | 12-13 | 50-118 |
| 25, 20 virtual threads | SDK | 2340-2925 | 6.4-7.9 | 13-19 | 136-442 |
| | OkHttp | 2694-2975 | 6.5-6.9 | 12-16 | 68-98 |
| 25, 200 platform threads | SDK | 21001-22819 | 7.1-8.4 | 21-33 | 84-97 |
| | OkHttp | 26844-28648 | 6.5-6.7 | 11-20 | 39-47 |
| 25, 200 virtual threads | SDK | 17366-22985 | 7.4-8.3 | 21-69 | 72-77 |
| | OkHttp | 24580-27884 | 6.7-7.1 | 15-29 | 46-51 |
| 17, 20 platform threads | SDK | 2739-3031 | 6.1-7.0 | 10-13 | 160-434 |
| | OkHttp | 2967-3179 | 6.0-6.5 | 8-10 | 42-168 |
| 17, 200 platform threads | SDK | 25511-29392 | 6.2-7.1 | 13-16 | 94-146 |
| | OkHttp | 29149-29713 | 6.4-6.5 | 9-11 | 42-48 |

No call failed. Both clients reuse connections: they opened one for each caller in the warm-up (205
for 200 callers in one round of the SDK), and none after it. OkHttp needs a pool of 200 idle
connections for that. Its default keeps 5, so it closes and reopens the others. With 200 virtual
threads the SDK's process had at most 80 platform threads.

The JDK client passes a reply between threads, so it uses more CPU, 20 to 130 microseconds for each
call after the first round. With 200 callers on a busy machine that also costs throughput and gives a
longer tail.

A shorter rerun the same day, after the SDK got separate clients for the API and the PDP, had no
failed call either. The machine was busier. `--args=short` runs one round. With 200 platform threads:

| Java | SDK, calls/s | OkHttp, calls/s | Rounds | Load average |
| --- | --- | --- | --- | --- |
| 25 | 19880 | 28227 | 1 | 92 |
| 17 | 14543-18802 | 23010-29750 | 3, OkHttp 2 | 23-66 |

The separate clients did not make checks slower. The versions before and after that change ran in turn
on Java 17, in 10 pairs of rounds with 200 platform threads and 130000 checks each, over plain HTTP.
The new one made 1.00 times as many calls per second at the median, and 0.96 to 1.16 times in single
pairs. No call failed.

## HTTP/1.1 and HTTP/2 over TLS

`./gradlew loadTest --args=https` sends calls with the JDK client alone to a local server that takes
5 ms. Three rounds on Java 25, on the same machine, with other work running:

| Callers | Protocol | p50 ms | p99 ms | Connections |
| --- | --- | --- | --- | --- |
| 1 | HTTP/1.1 | 7.5-8.7 | 21-26 | 1 |
| | HTTP/2 | 7.1-8.2 | 17-30 | 1 |
| 20 | HTTP/1.1 | 7.0-7.4 | 20-27 | 20 |
| | HTTP/2 | 7.4-7.8 | 20-83 | 1 |

On Linux, 200 calls at the same moment, each on a new TLS connection, all worked: 10 rounds on Java 17
and 25, in a container with 2 processors, for the SDK, the JDK client alone and OkHttp. With HTTP/1.1
the connections took 0.3 to 0.5 s at the median with all three. On macOS such a burst can fail with
"Connection reset by peer", with the JDK client alone too.

## Idle connections that the server closes

The test opens 200 connections, closes all of them on the server, waits, and sends 200 checks. It
does this 5 times, with retries off in both clients.

| Wait | SDK, Java 25 | SDK, Java 17 | OkHttp, Java 25 | OkHttp, Java 17 |
| --- | --- | --- | --- | --- |
| 0 ms | 133 of 1000 failed | 272 of 1000 | 802 of 1000 | 764 of 1000 |
| 50 ms | 0 of 1000 | 0 of 1000 | 778 of 1000 | 685 of 1000 |

In a rerun on a busier machine, 4 of 1000 SDK calls failed on Java 17 after 50 ms.

The JDK client watches idle connections and drops a closed one at once. OkHttp finds out when it
sends. Its default is to send again, a create included, so the SDK would have to turn that off.

A decision that meets a connection at the moment it closes is sent again. A create fails with
`PermitConnectionException`, because the server may have acted on it.

## Settings of the JVM

The number of connections is not limited, and an idle one stays open for 30 seconds on current
versions and up to 20 minutes on early ones. `jdk.httpclient.connectionPoolSize` and
`jdk.httpclient.keepalive.timeout` change that for every client in the JVM. The SDK does not set them.
