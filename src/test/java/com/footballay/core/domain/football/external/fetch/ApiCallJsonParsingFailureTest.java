package com.footballay.core.domain.football.external.fetch;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Jackson 3 의 JacksonException 은 IOException 이 아니므로, 깨진 JSON 도 호출 문맥이 담긴 예외로 감싸는지 확인합니다.
 */
class ApiCallJsonParsingFailureTest {

    @DisplayName("api 응답 JSON 이 깨져 있으면 요청 정보를 담은 예외로 감싼다")
    @Test
    void wrapsMalformedApiResponse() {
        ApiCallServiceImpl apiCallService = new ApiCallServiceImpl(new JsonMapper());
        ReflectionTestUtils.setField(apiCallService, "key", "test-key");
        ReflectionTestUtils.setField(apiCallService, "client", clientReturning("{\"response\": ["));

        assertThatThrownBy(() -> apiCallService.leagueInfo(39L))
                .isExactlyInstanceOf(RuntimeException.class)
                .hasMessage("Api-Football call error :: leagueId=39")
                .hasCauseInstanceOf(JacksonException.class);
    }

    private static OkHttpClient clientReturning(String body) {
        return new OkHttpClient.Builder()
                .addInterceptor(chain -> new Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(ResponseBody.create(body, MediaType.get("application/json")))
                        .build())
                .build();
    }
}
