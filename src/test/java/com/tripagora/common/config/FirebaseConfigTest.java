package com.tripagora.common.config;

import com.google.firebase.FirebaseApp;
import com.google.firebase.ImplFirebaseTrampolines;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 운영은 서비스 계정 키를 파일이 아니라 환경 변수(JSON 문자열)로 받는다
// 키는 테스트 안에서 만든 가짜 키다. Firebase 초기화는 네트워크에 접속하지 않는다
class FirebaseConfigTest {
    private static final String PROJECT_ID = "tripagora-test";

    @AfterEach
    void deleteApps() {
        FirebaseApp.getApps().forEach(FirebaseApp::delete);
    }

    @Test
    @DisplayName("JSON 문자열로 받은 서비스 계정 키로 Firebase를 초기화한다")
    void initializesFromJsonValue() throws Exception {
        FirebaseConfig config = new FirebaseConfig();
        ReflectionTestUtils.setField(config, "credentialsJson", serviceAccountJson());

        FirebaseApp app = config.firebaseApp();

        assertThat(ImplFirebaseTrampolines.getProjectId(app)).isEqualTo(PROJECT_ID);
    }

    @Test
    @DisplayName("JSON이 서비스 계정 키 형식이 아니면 기동에 실패한다")
    void failsOnInvalidJson() {
        FirebaseConfig config = new FirebaseConfig();
        ReflectionTestUtils.setField(config, "credentialsJson", "{}");

        assertThatThrownBy(config::firebaseApp).isInstanceOf(IOException.class);
    }

    private static String serviceAccountJson() throws NoSuchAlgorithmException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        // PEM 줄바꿈은 JSON 문자열 안의 \n 으로 쓴다
        String privateKey = Base64.getMimeEncoder(64, new byte[]{'\n'})
                .encodeToString(generator.generateKeyPair().getPrivate().getEncoded())
                .replace("\n", "\\n");

        return """
                {"type": "service_account",
                 "project_id": "%s",
                 "private_key_id": "test-key-id",
                 "private_key": "-----BEGIN PRIVATE KEY-----\\n%s\\n-----END PRIVATE KEY-----\\n",
                 "client_email": "firebase-adminsdk@%s.iam.gserviceaccount.com",
                 "client_id": "1",
                 "token_uri": "https://oauth2.googleapis.com/token"}
                """.formatted(PROJECT_ID, privateKey, PROJECT_ID);
    }
}
