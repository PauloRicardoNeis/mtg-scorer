package io.mtgscorer.api.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

class FrameworkProblemHandlerTests {
  private final FrameworkProblemHandler handler = new FrameworkProblemHandler();

  @Test
  void aProblemWithoutAnInstanceNamesTheRequestPath() {
    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.NOT_FOUND);

    ResponseEntity<Object> response = respond(problem);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(response.getBody()).isSameAs(problem);
    assertThat(problem.getInstance()).isEqualTo(URI.create("/api/v1/not-a-route"));
  }

  @Test
  void anInstanceAlreadySetIsKept() {
    ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.NOT_FOUND);
    problem.setInstance(URI.create("/elsewhere"));

    respond(problem);

    assertThat(problem.getInstance()).isEqualTo(URI.create("/elsewhere"));
  }

  @Test
  void aBodyThatIsNotAProblemIsLeftAlone() {
    assertThat(respond("text").getBody()).isEqualTo("text");
  }

  private ResponseEntity<Object> respond(Object body) {
    var request = new ServletWebRequest(new MockHttpServletRequest("GET", "/api/v1/not-a-route"));
    return handler.createResponseEntity(body, new HttpHeaders(), HttpStatus.NOT_FOUND, request);
  }
}
