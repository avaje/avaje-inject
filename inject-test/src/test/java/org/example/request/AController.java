package org.example.request;

import io.javalin.http.Context;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

@Singleton
public class AController {

  @Inject
  AService service;

  Context context;

  @Inject
  AController withContext(Context context) {
    this.context = context;
    return this;
  }

  public String get() {
    return "hi " + context.toString() + service.hi();
  }
}
