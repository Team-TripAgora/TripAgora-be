package com.tripagora.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Utilities;

@Configuration
public class S3Config {
    @Value("${cloud.aws.region.static}")
    private String region;

    // 자격 증명은 SDK 기본 체인으로 찾는다 (운영은 EC2 인스턴스 역할, 로컬은 AWS_ACCESS_KEY_ID·AWS_SECRET_ACCESS_KEY 환경 변수나 ~/.aws 설정)
    @Bean
    public S3Client s3Client() {
        return S3Client.builder()
                .region(Region.of(region))
                .credentialsProvider(DefaultCredentialsProvider.builder().build())
                .build();
    }

    // 업로드한 파일의 공개 URL을 만든다. 네트워크를 쓰지 않는다
    @Bean
    public S3Utilities s3Utilities() {
        return S3Utilities.builder()
                .region(Region.of(region))
                .build();
    }
}
