package com.tripagora.common;

import com.tripagora.support.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApiDocsTest extends IntegrationTest {

    @Test
    @DisplayName("API 문서(JSON)는 토큰 없이 열리고, JWT 입력 방식과 컨트롤러 태그가 들어 있다")
    void apiDocsArePublic() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Trip Agora API"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.paths['/api/trips/search'].get.tags[0]").value("여행"));
    }

    @Test
    @DisplayName("로그인 사용자 ID(@AuthenticationPrincipal)는 문서의 요청 파라미터로 나오지 않는다")
    void authenticationPrincipalIsHidden() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("\"name\":\"userId\""))));
    }

    @Test
    @DisplayName("Swagger UI 화면은 토큰 없이 열린다")
    void swaggerUiIsPublic() throws Exception {
        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("문서 경로를 열어도 인증이 필요한 API는 그대로 401이다")
    void protectedApiStillNeedsToken() throws Exception {
        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized());
    }
}
