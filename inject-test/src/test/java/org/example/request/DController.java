package org.example.request;

import io.avaje.http.api.Controller;
import io.avaje.jex.http.Context;

@Controller
public class DController {

  final AService service;
  final Context context;

  DController(AService service, Context context) {
    this.service = service;
    this.context = context;
  }
}
