package com.alpha.core.web;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/** ApiResult 不变式：isSuccess 与 code 强一致、失败不携带 data、details 归一化。 */
class ApiResultTest {

  @Test
  void successWithoutDataUsesSuccessDefinition() {
    ApiResult<Void> result = ApiResult.success();
    assertThat(result.isSuccess()).isTrue();
    assertThat(result.code()).isEqualTo(ApiResult.SUCCESS_CODE);
    assertThat(result.code()).isEqualTo("WEB.0000");
    assertThat(result.message()).isEqualTo(WebError.SUCCESS.message());
    assertThat(result.data()).isNull();
    assertThat(result.details()).isEmpty();
    assertThat(result.traceId()).isNull();
    assertThat(result.timestamp()).isNotNull();
  }

  @Test
  void successWithDataAndTraceIdKeepsPayload() {
    ApiResult<String> result = ApiResult.success("payload", "trace-1");
    assertThat(result.data()).isEqualTo("payload");
    assertThat(result.traceId()).isEqualTo("trace-1");
    assertThat(result.details()).isEmpty();
  }

  @Test
  void failureUsesDefinitionCodeAndStandardMessage() {
    ApiResult<Void> result = ApiResult.failure(WebError.NOT_FOUND);
    assertThat(result.isSuccess()).isFalse();
    assertThat(result.code()).isEqualTo("WEB.0004");
    assertThat(result.message()).isEqualTo("请求资源不存在");
    assertThat(result.data()).isNull();
    assertThat(result.details()).isEmpty();
  }

  @Test
  void failureWithCustomMessageAndFieldDetails() {
    List<FieldError> details = List.of(new FieldError("order.name", "NAME_BLANK", "名称不能为空"));
    ApiResult<Void> result =
        ApiResult.failure(WebError.BAD_REQUEST, "请求参数有误", details, "trace-9");

    assertThat(result.message()).isEqualTo("请求参数有误");
    assertThat(result.details()).hasSize(1).first().satisfies(fieldError -> {
      assertThat(((FieldError) fieldError).field()).isEqualTo("order.name");
      assertThat(((FieldError) fieldError).code()).isEqualTo("NAME_BLANK");
    });
    assertThat(result.traceId()).isEqualTo("trace-9");
  }

  @Test
  void successFlagMustAgreeWithCode() {
    assertThatIllegalArgumentException().isThrownBy(() -> new ApiResult<>(
        false, ApiResult.SUCCESS_CODE, "m", null, null, null, Instant.now()));
    assertThatIllegalArgumentException().isThrownBy(() -> new ApiResult<>(
        true, "WEB.0001", "m", null, null, null, Instant.now()));
  }

  @Test
  void failedResponseMustNotCarryData() {
    assertThatIllegalArgumentException().isThrownBy(() -> new ApiResult<>(
        false, "WEB.0001", "m", "data", null, null, Instant.now()));
  }

  @Test
  void compactConstructorNormalisesMessageAndDetails() {
    FieldError fieldError = new FieldError("name", "X", "必填");
    ApiResult<String> result = new ApiResult<>(
        true, ApiResult.SUCCESS_CODE, null, "d", Arrays.asList(null, fieldError), null, Instant.now());

    assertThat(result.message()).isEqualTo("");
    assertThat(result.details()).containsExactly(fieldError);
  }

  @Test
  void withTraceIdReturnsCopyWithoutTouchingOriginal() {
    ApiResult<String> original = ApiResult.success("d");
    ApiResult<String> copy = original.withTraceId("trace-2");

    assertThat(copy.traceId()).isEqualTo("trace-2");
    assertThat(copy.data()).isEqualTo("d");
    assertThat(copy.code()).isEqualTo(original.code());
    assertThat(copy.timestamp()).isEqualTo(original.timestamp());
    assertThat(original.traceId()).isNull();
  }

  @Test
  void failureRejectsNullErrorDefinition() {
    assertThatNullPointerException().isThrownBy(() -> ApiResult.failure(null));
  }
}
