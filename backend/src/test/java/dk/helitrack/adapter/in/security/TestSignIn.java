package dk.helitrack.adapter.in.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.function.UnaryOperator;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * A sign-in service for tests (Sub-Task 3.6.1). It serves real keys over HTTP, so that the backend
 * checks a token exactly as it does in operation.
 */
public final class TestSignIn {

  private static final String AUDIENCE = "helitrack-api";

  private static final RSAKey KEY = newKey("test");
  private static final String ISSUER = serve(KEY);

  static volatile boolean away;

  private TestSignIn() {}

  public static void register(DynamicPropertyRegistry registry) {
    registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
    registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> ISSUER + "/keys");
  }

  public static String token() {
    return token(claims -> claims);
  }

  /** With exactly these roles. */
  static String tokenFor(String... roles) {
    return token(claims -> claims.claim("roles", List.of(roles)));
  }

  public static StompHeaders stompHeaders() {
    StompHeaders headers = new StompHeaders();
    headers.add("Authorization", "Bearer " + token());
    return headers;
  }

  static String token(UnaryOperator<JWTClaimsSet.Builder> change) {
    return sign(KEY, change);
  }

  static String tokenOfSomebodyElse() {
    // The same key id, so the backend finds a key and has to notice that it does not fit.
    return sign(newKey("test"), claims -> claims);
  }

  /** The backend has to ask for the keys again. */
  static String tokenWithUnknownKey() {
    return sign(newKey("new"), claims -> claims);
  }

  static String tokenWithoutSignature() {
    return new PlainJWT(claims().build()).serialize();
  }

  private static JWTClaimsSet.Builder claims() {
    return new JWTClaimsSet.Builder()
        .issuer(ISSUER)
        .audience(AUDIENCE)
        .subject("7d9c6a52-0000-4000-8000-000000000001")
        .claim("preferred_username", "op-7")
        .claim("roles", List.of("operator"))
        .expirationTime(Date.from(Instant.now().plusSeconds(300)));
  }

  private static String sign(RSAKey key, UnaryOperator<JWTClaimsSet.Builder> change) {
    try {
      SignedJWT jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
              change.apply(claims()).build());
      jwt.sign(new RSASSASigner(key));
      return jwt.serialize();
    } catch (JOSEException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static RSAKey newKey(String id) {
    try {
      return new RSAKeyGenerator(2048).keyID(id).generate();
    } catch (JOSEException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static String serve(RSAKey key) {
    try {
      HttpServer server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      byte[] keys =
          new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
      server.createContext(
          "/keys",
          exchange -> {
            if (away) {
              exchange.sendResponseHeaders(503, -1);
            } else {
              exchange.sendResponseHeaders(200, keys.length);
              exchange.getResponseBody().write(keys);
            }
            exchange.close();
          });
      server.start();
      return "http://127.0.0.1:" + server.getAddress().getPort();
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }
}
