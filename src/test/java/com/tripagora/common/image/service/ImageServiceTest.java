package com.tripagora.common.image.service;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.tripagora.common.image.exception.ImageDeletionFailedException;
import com.tripagora.common.image.exception.ImageUploadFailedException;
import com.tripagora.common.image.exception.UnSupportedImageFormatException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Utilities;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

// S3 클라이언트를 목으로 바꿔, 실제 AWS에 접속하지 않고 올리려는 키·형식을 확인한다
// 주소는 실제 S3Utilities로 만든다 (네트워크를 쓰지 않는다)
// URL 다운로드는 테스트 안에서 띄운 HTTP 서버로 확인한다 (외부 네트워크 없음)
class ImageServiceTest {
    private static final String BUCKET = "test-bucket";
    private static final byte[] IMAGE_BYTES = {1, 2, 3};

    private static final String BUCKET_URL = "https://" + BUCKET + ".s3.ap-northeast-2.amazonaws.com/";

    private final S3Client s3Client = mock(S3Client.class);
    private final S3Utilities s3Utilities = S3Utilities.builder().region(Region.AP_NORTHEAST_2).build();
    private final ImageService imageService = new ImageService(s3Client, s3Utilities);
    private static HttpServer server;
    private static ExecutorService serverThreads;

    // 로컬 HTTP 서버는 클래스마다 한 번만 띄운다 (테스트마다 포트를 새로 열면 Windows에서 가끔 소켓 오류가 난다)
    @BeforeAll
    static void startServer() throws IOException {
        serverThreads = Executors.newCachedThreadPool();
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.setExecutor(serverThreads);
        server.createContext("/photo", exchange -> respond(exchange, "image/png", IMAGE_BYTES));
        // 길이 없이(chunked) 보내는 응답
        server.createContext("/chunked", exchange -> respond(exchange, "image/png", IMAGE_BYTES, 0));
        server.createContext("/page", exchange -> respond(exchange, "text/html; charset=UTF-8", "<html></html>".getBytes()));
        server.createContext("/slow", exchange -> {
            try {
                Thread.sleep(8_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            respond(exchange, "image/png", IMAGE_BYTES);
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
        serverThreads.shutdownNow();
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(imageService, "bucketName", BUCKET);
    }

    @Test
    @DisplayName("PNG 파일은 .png 이름과 image/png 형식으로 올린다")
    void uploadsPngWithPngExtension() {
        String url = imageService.uploadImage(new MockMultipartFile("image", "photo.png", "image/png", IMAGE_BYTES));

        PutObjectRequest request = uploadedRequest();
        assertThat(request.bucket()).isEqualTo(BUCKET);
        assertThat(request.key()).startsWith("images/").endsWith(".png");
        assertThat(request.contentType()).isEqualTo("image/png");
        assertThat(uploadedBody().optionalContentLength()).hasValue((long) IMAGE_BYTES.length);
        assertThat(url).isEqualTo(BUCKET_URL + request.key());
    }

    @Test
    @DisplayName("이미지 주소는 https://{버킷}.s3.{리전}.amazonaws.com/images/{파일} 형식이다 (DB에 저장된 기존 주소와 같은 형식)")
    void returnsVirtualHostedStyleUrl() {
        String url = imageService.uploadImage(new MockMultipartFile("image", "photo.png", "image/png", IMAGE_BYTES));

        assertThat(url).matches("https://test-bucket\\.s3\\.ap-northeast-2\\.amazonaws\\.com/images/[0-9a-f-]{36}\\.png");
    }

    @Test
    @DisplayName("파일 이름에 확장자가 없으면 Content-Type으로 정한다 (image/jpeg → .jpg)")
    void usesContentTypeWhenFilenameHasNoExtension() {
        imageService.uploadImage(new MockMultipartFile("image", "photo", "image/jpeg", IMAGE_BYTES));

        assertThat(uploadedRequest().key()).endsWith(".jpg");
    }

    @Test
    @DisplayName("이미지가 아닌 파일은 올리지 않는다")
    void rejectsNonImageFile() {
        assertThatThrownBy(() -> imageService.uploadImage(new MockMultipartFile("image", "note.txt", "text/plain", IMAGE_BYTES)))
                .isInstanceOf(UnSupportedImageFormatException.class);

        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    @DisplayName("URL 이미지는 응답의 Content-Type으로 올린다 (PNG → .png, image/png)")
    void uploadsUrlImageWithResponseContentType() {
        String url = imageService.uploadImageFromUrl(serverUrl("/photo"));

        PutObjectRequest request = uploadedRequest();
        assertThat(request.key()).startsWith("images/").endsWith(".png");
        assertThat(request.contentType()).isEqualTo("image/png");
        assertThat(uploadedBody().optionalContentLength()).hasValue((long) IMAGE_BYTES.length);
        assertThat(url).isEqualTo(BUCKET_URL + request.key());
    }

    @Test
    @DisplayName("길이를 알리지 않는 URL 응답도 다 읽어서 올린다")
    void uploadsUrlImageWithoutContentLength() {
        imageService.uploadImageFromUrl(serverUrl("/chunked"));

        assertThat(uploadedRequest().key()).endsWith(".png");
        assertThat(uploadedBody().optionalContentLength()).hasValue((long) IMAGE_BYTES.length);
    }

    @Test
    @DisplayName("이미지가 아닌 URL은 올리지 않는다")
    void rejectsNonImageUrl() {
        assertThatThrownBy(() -> imageService.uploadImageFromUrl(serverUrl("/page")))
                .isInstanceOf(UnSupportedImageFormatException.class);

        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    @DisplayName("URL 응답이 5초 안에 오지 않으면 기다리지 않고 실패한다")
    void failsWhenUrlRespondsTooSlowly() {
        Instant start = Instant.now();

        assertThatThrownBy(() -> imageService.uploadImageFromUrl(serverUrl("/slow")))
                .isInstanceOf(ImageUploadFailedException.class);

        assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(7));
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    @DisplayName("S3 이미지 주소에서 파일 키를 꺼내 지운다")
    void deletesByKeyFromS3Url() {
        imageService.deleteImage(BUCKET_URL + "images/abc.jpg");

        verify(s3Client).deleteObject(deleteRequest("images/abc.jpg"));
    }

    @Test
    @DisplayName("주소 뒤에 쿼리가 붙어 있어도 파일 키만 꺼낸다")
    void ignoresQueryString() {
        imageService.deleteImage(BUCKET_URL + "images/abc.jpg?versionId=1");

        verify(s3Client).deleteObject(deleteRequest("images/abc.jpg"));
    }

    @Test
    @DisplayName("버킷 주소가 아닌 URL은 지우지 않는다 (쿼리 안에 버킷 주소가 들어 있어도)")
    void rejectsUrlOfOtherHost() {
        String otherHostUrl = "https://example.com/go?to=" + BUCKET_URL + "images/abc.jpg";

        assertThatThrownBy(() -> imageService.deleteImage(otherHostUrl))
                .isInstanceOf(ImageDeletionFailedException.class);

        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    private String serverUrl(String path) {
        return "http://localhost:" + server.getAddress().getPort() + path;
    }

    private static void respond(HttpExchange exchange, String contentType, byte[] body) throws IOException {
        respond(exchange, contentType, body, body.length);
    }

    // responseLength가 0이면 길이 헤더 없이 chunked로 보낸다
    private static void respond(HttpExchange exchange, String contentType, byte[] body, long responseLength) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(200, responseLength);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private PutObjectRequest uploadedRequest() {
        ArgumentCaptor<PutObjectRequest> request = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client).putObject(request.capture(), any(RequestBody.class));
        return request.getValue();
    }

    private RequestBody uploadedBody() {
        ArgumentCaptor<RequestBody> body = ArgumentCaptor.forClass(RequestBody.class);
        verify(s3Client).putObject(any(PutObjectRequest.class), body.capture());
        return body.getValue();
    }

    private static DeleteObjectRequest deleteRequest(String key) {
        return DeleteObjectRequest.builder().bucket(BUCKET).key(key).build();
    }
}
