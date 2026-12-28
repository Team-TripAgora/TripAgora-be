package com.tripagora.auth.service;

import com.tripagora.auth.dto.ReissueRequest;
import com.tripagora.auth.dto.ReissueResponse;
import com.tripagora.auth.entity.RefreshToken;
import com.tripagora.auth.exception.RefreshTokenInvalidException;
import com.tripagora.auth.repository.RefreshTokenRepository;
import com.tripagora.auth.util.JWTUtil;
import com.tripagora.auth.util.TokenClaims;
import com.tripagora.auth.util.TokenType;
import com.tripagora.user.entity.User;
import com.tripagora.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Transactional
public class JWTService {
    // 앱은 401을 받은 요청마다 재발급을 따로 보낸다. 먼저 끝난 요청이 토큰을 바꿔도
    // 함께 보낸 나머지가 실패하지 않게 바로 앞 토큰을 이 시간 동안 받아 준다
    private static final Duration PREVIOUS_TOKEN_GRACE_PERIOD = Duration.ofSeconds(30);

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final JWTUtil jwtUtil;
    private final Clock clock;

    public ReissueResponse reissue(ReissueRequest reissueRequest) {
        String refreshToken = reissueRequest.refreshToken();

        long userId = jwtUtil.parse(refreshToken, TokenType.REFRESH)
                .map(TokenClaims::userId)
                .orElseThrow(RefreshTokenInvalidException::new);
        // 같은 사용자의 재발급을 줄 세운다. 락을 얻은 뒤에 읽어야 앞 요청이 바꾼 토큰이 보인다
        User user = userRepository.findByIdForUpdate(userId).orElseThrow(RefreshTokenInvalidException::new);
        RefreshToken savedToken = refreshTokenRepository.findByUserIdAndToken(userId, refreshToken)
                .orElseThrow(RefreshTokenInvalidException::new);
        LocalDateTime now = LocalDateTime.now(clock);

        if (savedToken.isCurrent(refreshToken)) {
            savedToken.updateToken(createToken(user, TokenType.REFRESH), now);
        } else if (!savedToken.isRecentlyReplaced(refreshToken, now, PREVIOUS_TOKEN_GRACE_PERIOD)) {
            throw new RefreshTokenInvalidException();
        }

        return new ReissueResponse(createToken(user, TokenType.ACCESS), savedToken.getToken());
    }

    // 로그인·역할 전환. 앞에 쓰던 토큰은 유예 없이 바로 무효가 된다
    public ReissueResponse issueTokensForUser(User user) {
        String newAccessToken = createToken(user, TokenType.ACCESS);
        String newRefreshToken = createToken(user, TokenType.REFRESH);

        deleteRefreshTokenByUserId(user.getId());
        saveRefreshToken(user, newRefreshToken);

        return new ReissueResponse(newAccessToken, newRefreshToken);
    }

    private String createToken(User user, TokenType type) {
        return jwtUtil.createToken(user.getId(), user.getRole().name(), type);
    }

    private void saveRefreshToken(User user, String token) {
        RefreshToken refreshEntity = RefreshToken.builder()
                .user(user)
                .token(token)
                .build();

        refreshTokenRepository.save(refreshEntity);
    }

    // 토큰을 바꾸는 곳은 모두 사용자 행을 먼저 잠근다. 순서가 다르면 재발급과 겹칠 때 교착 상태가 된다
    public void deleteRefreshTokenByUserId(Long userId) {
        userRepository.findByIdForUpdate(userId);
        refreshTokenRepository.deleteByUserId(userId);
    }
}