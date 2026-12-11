package org.example.request;

import io.helidon.webserver.http.ServerRequest;
import io.helidon.webserver.http.ServerResponse;
import jakarta.inject.Singleton;
import org.example.generic.MyObj;
import org.example.generic.ReadService;

/**
 * Controller with request scoped dependencies and generic parameter.
 */
@Singleton
public class CController {

  final ReadService<MyObj, Integer> readService;
  final ServerRequest request;
  final ServerResponse response;

  CController(ReadService<MyObj, Integer> readService, ServerRequest request, ServerResponse response) {
    this.readService = readService;
    this.request = request;
    this.response = response;
  }

  public String get() {
    return "hi " + request.toString() + response.toString() + readService.toString();
  }
}
