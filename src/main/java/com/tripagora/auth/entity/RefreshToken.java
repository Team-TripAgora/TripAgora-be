package com.tripagora.auth.entity;

import com.tripagora.user.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "refresh_token")
public class RefreshToken {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, unique = true)
    private String token;

    // 재발급으로 바뀌기 바로 앞의 토큰과 바뀐 시각. 로그인·역할 전환으로 새로 발급하면 비어 있다
    private String previousToken;
    private LocalDateTime rotatedAt;

    @Builder
    public RefreshToken(User user, String token) {
        this.user = user;
        this.token = token;
    }

    public void updateToken(String newToken, LocalDateTime rotatedAt) {
        this.previousToken = this.token;
        this.token = newToken;
        this.rotatedAt = rotatedAt;
    }

    public boolean isCurrent(String token) {
        return this.token.equals(token);
    }

    // 바뀐 지 gracePeriod가 지나지 않은 바로 앞 토큰인지
    public boolean isRecentlyReplaced(String token, LocalDateTime now, Duration gracePeriod) {
        return token.equals(previousToken) && !now.isAfter(rotatedAt.plus(gracePeriod));
    }
}