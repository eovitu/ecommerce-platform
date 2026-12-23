package com.ecommerce.catalog;

import com.ecommerce.platform.web.ApiException;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** O limite do multipart estoura antes do controlador, e o tratamento comum não sabe que é uma imagem. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class UploadErrorHandler {

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ProblemDetail> tooLarge() {
        ApiException error = ImageProcessor.tooLarge();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(error.status(), error.getMessage());
        problem.setTitle(error.title());
        problem.setProperty("code", error.code());
        problem.setProperty("correlationId", MDC.get("correlationId"));
        return ResponseEntity.status(error.status()).body(problem);
    }
}
