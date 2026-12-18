package org.example.request;

import io.helidon.webserver.http.ServerRequest;
import io.helidon.webserver.http.ServerResponse;
import jakarta.inject.Singleton;

/**
 * Controller with request scoped dependencies (request and response).
 * <p>
 * The request scoped dependencies are automatically detected and a
 * BeanFactory2 implementation is generated instead of singleton di.
 */
@Singleton
public class BController {

  final AService service;
  final ServerRequest request;
  final ServerResponse response;

  BController(AService service, ServerRequest request, ServerResponse response) {
    this.service = service;
    this.request = request;
    this.response = response;
  }

  public String get() {
    return "hi " + request.toString() + response.toString() + service.hi();
  }
}
