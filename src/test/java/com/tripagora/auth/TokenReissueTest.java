package com.tripagora.auth;

import com.jayway.jsonpath.JsonPath;
import com.tripagora.auth.util.TokenType;
import com.tripagora.support.ConcurrentRequests;
import com.tripagora.support.IntegrationTest;
import com.tripagora.user.entity.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 리프레시 토큰으로 토큰을 다시 받는다 (재발급할 때마다 리프레시 토큰도 새것으로 바뀐다)
class TokenReissueTest extends IntegrationTest {
    private static final long USER = 1L;
    private static final String INVALID_TOKEN_MESSAGE = "유효하지 않은 리프레시 토큰입니다.";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        fixture.traveler(USER);
    }

    @Test
    @DisplayName("토큰을 받은 직후(같은 초)에 연달아 재발급해도 매번 새 토큰이 나온다")
    void reissuesRepeatedlyWithinTheSameSecond() throws Exception {
        String refreshToken = savedRefreshToken();

        String firstReissued = refreshTokenOf(reissue(refreshToken).andExpect(status().isOk()));
        String secondReissued = refreshTokenOf(reissue(firstReissued).andExpect(status().isOk()));

        assertThat(firstReissued).isNotEqualTo(refreshToken);
        assertThat(secondReissued).isNotEqualTo(firstReissued);
        assertThat(storedTokens()).containsExactly(secondReissued);
    }

    @RepeatedTest(3)
    @DisplayName("같은 토큰으로 재발급이 동시에 와도 모두 성공하고 같은 리프레시 토큰을 받는다")
    void reissuesConcurrentlyWithTheSameToken() throws Exception {
        String refreshToken = savedRefreshToken();

        ConcurrentRequests.Result result = ConcurrentRequests.send(mockMvc, 5, i -> reissueRequest(refreshToken));

        assertThat(result.statuses()).containsOnly(200);
        List<String> reissuedTokens = result.bodies().stream().map(TokenReissueTest::refreshTokenOf).distinct().toList();
        assertThat(reissuedTokens).hasSize(1).doesNotContain(refreshToken);
        assertThat(storedTokens()).isEqualTo(reissuedTokens);
    }

    @Test
    @DisplayName("방금 바뀐 토큰으로 30초 안에 다시 요청하면 지금 토큰을 돌려준다")
    void returnsCurrentTokenForJustReplacedToken() throws Exception {
        Instant reissuedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        clock.fixAt(reissuedAt);
        String refreshToken = savedRefreshToken();
        String current = refreshTokenOf(reissue(refreshToken).andExpect(status().isOk()));

        clock.fixAt(reissuedAt.plusSeconds(30));

        assertThat(refreshTokenOf(reissue(refreshToken).andExpect(status().isOk()))).isEqualTo(current);
        assertThat(storedTokens()).containsExactly(current);
    }

    @Test
    @DisplayName("바뀐 지 30초가 지난 토큰은 거절하고, 지금 토큰은 계속 쓸 수 있다")
    void rejectsReplacedTokenAfterThirtySeconds() throws Exception {
        Instant reissuedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        clock.fixAt(reissuedAt);
        String refreshToken = savedRefreshToken();
        String current = refreshTokenOf(reissue(refreshToken).andExpect(status().isOk()));

        clock.fixAt(reissuedAt.plusSeconds(31));

        expectRejected(refreshToken);
        reissue(current).andExpect(status().isOk());
    }

    @Test
    @DisplayName("두 번 전에 쓰던 토큰은 30초 안이어도 거절한다")
    void rejectsTokenReplacedTwice() throws Exception {
        String refreshToken = savedRefreshToken();
        String second = refreshTokenOf(reissue(refreshToken).andExpect(status().isOk()));
        reissue(second).andExpect(status().isOk());

        expectRejected(refreshToken);
    }

    @Test
    @DisplayName("로그아웃하면 방금 바뀐 토큰도 쓸 수 없다")
    void rejectsPreviousTokenAfterLogout() throws Exception {
        String refreshToken = savedRefreshToken();
        String current = refreshTokenOf(reissue(refreshToken).andExpect(status().isOk()));

        mockMvc.perform(post("/api/auth/logout").header("Authorization", bearer(USER, Role.TRAVELER)))
                .andExpect(status().isOk());

        expectRejected(refreshToken);
        expectRejected(current);
    }

    @Test
    @DisplayName("역할 전환처럼 토큰을 새로 발급하면 앞에 쓰던 토큰은 바로 쓸 수 없다")
    void rejectsPreviousTokenAfterNewTokensAreIssued() throws Exception {
        String refreshToken = savedRefreshToken();
        String current = refreshTokenOf(reissue(refreshToken).andExpect(status().isOk()));

        String issued = refreshTokenOf(mockMvc.perform(switchToGuide()).andExpect(status().isOk()));

        expectRejected(refreshToken);
        expectRejected(current);
        assertThat(storedTokens()).containsExactly(issued);
    }

    @RepeatedTest(3)
    @DisplayName("재발급과 역할 전환·로그아웃이 동시에 와도 서버 오류가 나지 않는다")
    void reissueDoesNotFailWithOtherTokenChanges() throws Exception {
        String refreshToken = savedRefreshToken();

        ConcurrentRequests.Result result = ConcurrentRequests.send(mockMvc, 6, i -> switch (i) {
            case 0 -> switchToGuide();
            case 1 -> post("/api/auth/logout").header("Authorization", bearer(USER, Role.TRAVELER));
            default -> reissueRequest(refreshToken);
        });

        assertThat(result.statuses().subList(0, 2)).containsOnly(200);
        assertThat(result.statuses().subList(2, 6)).allMatch(status -> status == 200 || status == 401);
        assertThat(storedTokens()).hasSizeLessThanOrEqualTo(1);
    }

    private String savedRefreshToken() {
        String refreshToken = jwtUtil.createToken(USER, Role.TRAVELER.name(), TokenType.REFRESH);
        jdbcTemplate.update("INSERT INTO refresh_token (token, user_id) VALUES (?, ?)", refreshToken, USER);
        return refreshToken;
    }

    private List<String> storedTokens() {
        return jdbcTemplate.queryForList("SELECT token FROM refresh_token WHERE user_id = ?", String.class, USER);
    }

    private void expectRejected(String refreshToken) throws Exception {
        reissue(refreshToken)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(INVALID_TOKEN_MESSAGE));
    }

    private ResultActions reissue(String refreshToken) throws Exception {
        return mockMvc.perform(reissueRequest(refreshToken));
    }

    private MockHttpServletRequestBuilder reissueRequest(String refreshToken) {
        return post("/api/auth/reissue")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}");
    }

    private MockHttpServletRequestBuilder switchToGuide() {
        return post("/api/users/me/switch-to-guide").header("Authorization", bearer(USER, Role.TRAVELER));
    }

    private static String refreshTokenOf(ResultActions result) throws Exception {
        return refreshTokenOf(result.andReturn().getResponse().getContentAsString());
    }

    private static String refreshTokenOf(String body) {
        return JsonPath.read(body, "$.data.refreshToken");
    }
}
