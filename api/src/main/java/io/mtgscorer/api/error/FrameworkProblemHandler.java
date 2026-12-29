package io.mtgscorer.api.error;

import java.net.URI;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Renders Spring MVC's own rejections (unknown route, method, media type) as Problem Details that
 * name the request path. Spring Framework 7.1 stopped filling in {@code instance}, which the
 * published problem format carries. Spring Boot's default handler backs off in favour of this one.
 */
@RestControllerAdvice
public class FrameworkProblemHandler extends ResponseEntityExceptionHandler {

  @Override
  protected ResponseEntity<Object> createResponseEntity(
      Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    if (body instanceof ProblemDetail problem && problem.getInstance() == null) {
      String path = ((ServletWebRequest) request).getRequest().getRequestURI();
      problem.setInstance(URI.create(path));
    }
    return super.createResponseEntity(body, headers, status, request);
  }
}
