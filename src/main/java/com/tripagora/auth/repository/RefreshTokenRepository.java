package com.tripagora.auth.repository;

import com.tripagora.auth.entity.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface RefreshTokenRepository extends JpaRepository <RefreshToken, Long> {
    // 지금 토큰이거나 바로 앞 토큰인 행
    @Query("SELECT r FROM RefreshToken r WHERE r.user.id = :userId AND (r.token = :token OR r.previousToken = :token)")
    Optional<RefreshToken> findByUserIdAndToken(@Param("userId") Long userId, @Param("token") String token);

    // 조회한 뒤 지우면 그 사이 다른 요청이 바꾼 행을 놓치거나 이미 없는 행을 지우려다 실패하므로 DELETE 한 번으로 지운다
    @Modifying
    @Query("DELETE FROM RefreshToken r WHERE r.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}