package com.alpha.core.exception;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

/** BaseException 体系契约：身份与动态信息分离、对外话术与运维话术分离。 */
class BaseExceptionContractTest {

  enum TestErrors implements ErrorDefinition {
    BUSINESS("TEST.001", "业务出错了"),
    SYSTEM("TEST.002", "系统开小差了");

    private final String code;
    private final String message;

    TestErrors(String code, String message) {
      this.code = code;
      this.message = message;
    }

    @Override
    public String code() {
      return code;
    }

    @Override
    public String message() {
      return message;
    }
  }

  @Test
  void businessExceptionExposesDefinitionCodeAndErrorInfo() {
    BusinessException exception = new BusinessException(TestErrors.BUSINESS);
    assertThat(exception.code()).isEqualTo("TEST.001");
    assertThat(exception.errorDefinition()).isEqualTo(TestErrors.BUSINESS);
    assertThat(exception.getMessage()).isEqualTo("[TEST.001] 业务出错了");
    assertThat(exception.getStackTrace()).isNotEmpty();
  }

  @Test
  void displayMessageAppendsUserDetailOnlyWhenPresent() {
    assertThat(new BusinessException(TestErrors.BUSINESS).withUserDetail("库存不足").displayMessage())
        .isEqualTo("业务出错了，库存不足");
    assertThat(new BusinessException(TestErrors.BUSINESS).withUserDetail("  ").displayMessage())
        .isEqualTo("业务出错了");
    assertThat(new BusinessException(TestErrors.BUSINESS).displayMessage()).isEqualTo("业务出错了");
  }

  @Test
  void systemExceptionHidesUserDetailButKeepsCause() {
    RuntimeException cause = new RuntimeException("connection refused");
    SystemException exception =
        new SystemException(TestErrors.SYSTEM, cause).withUserDetail("jdbc:mysql://internal-host/db");

    assertThat(exception.displayMessage()).isEqualTo("系统开小差了");
    assertThat(exception.getMessage()).doesNotContain("internal-host");
    assertThat(exception.getCause()).isSameAs(cause);
    assertThat(exception.getStackTrace()).isNotEmpty();
  }

  @Test
  void logMessageIncludesLogDetailAndInsertionOrderedContext() {
    BaseException exception = new BusinessException(TestErrors.BUSINESS)
        .withLogDetail("cache miss")
        .withContext("orderId", 42)
        .withContext("retry", 2);

    assertThat(exception.getMessage())
        .isEqualTo("[TEST.001] 业务出错了 | LogDetail: [cache miss] | Context: {orderId=42, retry=2}");
    assertThat(exception.getLogContext())
        .containsExactly(entry("orderId", (Object) 42), entry("retry", (Object) 2));
  }

  @Test
  void getMessageReflectsContextAppendedAfterConstruction() {
    BaseException exception = new BusinessException(TestErrors.BUSINESS);
    String before = exception.getMessage();
    exception.withContext("late", Boolean.TRUE);
    assertThat(exception.getMessage()).isNotEqualTo(before).contains("late=true");
  }

  @Test
  void contextSnapshotIsUnmodifiable() {
    BaseException exception = new BusinessException(TestErrors.BUSINESS).withContext("k", "v");
    Map<String, Object> snapshot = exception.getLogContext();
    assertThatThrownBy(() -> snapshot.put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
    assertThat(snapshot).containsOnlyKeys("k");
  }

  @Test
  void nullDefinitionAndNullContextKeyAreRejected() {
    assertThatNullPointerException().isThrownBy(() -> new BusinessException(null));
    assertThatNullPointerException().isThrownBy(
        () -> new BusinessException(TestErrors.BUSINESS).withContext(null, 1));
  }

  @Test
  void domainExceptionSkipsOwnStackTraceButKeepsCauseStackTrace() {
    RuntimeException cause = new RuntimeException("root cause");
    DomainException withCause = new DomainException(TestErrors.BUSINESS, cause);

    assertThat(withCause.getStackTrace()).isEmpty();
    assertThat(withCause.getSuppressed()).isEmpty();
    assertThat(cause.getStackTrace()).isNotEmpty();

    assertThat(new DomainException(TestErrors.BUSINESS).getStackTrace()).isEmpty();
  }

  @Test
  void errorDefinitionErrorInfoJoinsCodeAndMessage() {
    assertThat(TestErrors.BUSINESS.errorInfo()).isEqualTo("[TEST.001] 业务出错了");
  }
}
