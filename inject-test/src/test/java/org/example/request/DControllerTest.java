package org.example.request;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.avaje.inject.xtra.ApplicationScope;
import io.avaje.jex.http.Context;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class DControllerTest {

  @Test
  void requestScopedController_usesHttpRequestFactory() {
    assertThrows(ClassNotFoundException.class, () -> Class.forName("org.example.request.DController$Factory"));
    assertThrows(ClassNotFoundException.class, () -> Class.forName("org.example.request.DController$DI"));
    assertTrue(ApplicationScope.scope().getOptional(DController.class).isEmpty());

    var factory = ApplicationScope.get(DController$RequestFactory.class);
    var context = Mockito.mock(Context.class);
    var controller = factory.create(context);
    assertSame(context, controller.context);
    assertSame(ApplicationScope.get(AService.class), controller.service);
  }
}
