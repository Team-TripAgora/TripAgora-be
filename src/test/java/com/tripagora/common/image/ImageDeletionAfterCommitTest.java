package com.tripagora.common.image;

import com.tripagora.common.image.event.ImageDeletionEvent;
import com.tripagora.support.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

// 커밋 뒤 S3 삭제: 커밋되면 지우고, 롤백되면 지우지 않는다. 요청 스레드가 아니라 이미지 삭제 전용 스레드에서 지운다
class ImageDeletionAfterCommitTest extends IntegrationTest {
    private static final String BUCKET = "test-bucket";
    private static final String IMAGE_URL = "https://" + BUCKET + ".s3.ap-northeast-2.amazonaws.com/images/old.jpg";

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Test
    @DisplayName("커밋되면 S3 파일을 지운다")
    void deletesAfterCommit() {
        transactionTemplate.executeWithoutResult(status ->
                eventPublisher.publishEvent(new ImageDeletionEvent(List.of(IMAGE_URL))));

        verify(s3Client, timeout(3_000)).deleteObject(deleteRequest(BUCKET, "images/old.jpg"));
    }

    @Test
    @DisplayName("롤백되면 S3 파일을 지우지 않는다")
    void keepsFileOnRollback() {
        transactionTemplate.executeWithoutResult(status -> {
            eventPublisher.publishEvent(new ImageDeletionEvent(List.of(IMAGE_URL)));
            status.setRollbackOnly();
        });

        verify(s3Client, after(1_000).never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    @DisplayName("요청 스레드가 아니라 이미지 삭제 전용 스레드에서 지운다")
    void deletesOnSeparateThread() throws Exception {
        CompletableFuture<String> deletingThread = new CompletableFuture<>();
        doAnswer(invocation -> {
            deletingThread.complete(Thread.currentThread().getName());
            return null;
        }).when(s3Client).deleteObject(any(DeleteObjectRequest.class));

        transactionTemplate.executeWithoutResult(status ->
                eventPublisher.publishEvent(new ImageDeletionEvent(List.of(IMAGE_URL))));

        assertThat(deletingThread.get(3, TimeUnit.SECONDS)).startsWith("image-delete-");
    }

    @Test
    @DisplayName("S3 삭제가 실패해도 요청(트랜잭션)은 성공한다")
    void ignoresDeletionFailure() {
        doThrow(new RuntimeException("S3 오류")).when(s3Client).deleteObject(any(DeleteObjectRequest.class));

        assertThatCode(() -> transactionTemplate.executeWithoutResult(status ->
                eventPublisher.publishEvent(new ImageDeletionEvent(List.of(IMAGE_URL)))))
                .doesNotThrowAnyException();

        verify(s3Client, timeout(3_000)).deleteObject(deleteRequest(BUCKET, "images/old.jpg"));
    }
}
