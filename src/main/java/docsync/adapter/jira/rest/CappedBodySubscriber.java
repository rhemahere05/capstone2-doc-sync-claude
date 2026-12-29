package docsync.adapter.jira.rest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

public final class CappedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {

    public static final int MAX_BODY_BYTES = 1024 * 1024;

    private final int maximumBytes;
    private final ByteArrayOutputStream body = new ByteArrayOutputStream();
    private final CompletableFuture<byte[]> result = new CompletableFuture<>();
    private Flow.Subscription subscription;
    private int receivedBytes;

    public CappedBodySubscriber() {
        this(MAX_BODY_BYTES);
    }

    CappedBodySubscriber(int maximumBytes) {
        if (maximumBytes < 0) {
            throw new IllegalArgumentException("Body limit must not be negative");
        }
        this.maximumBytes = maximumBytes;
    }

    @Override
    public CompletionStage<byte[]> getBody() {
        return result;
    }

    @Override
    public void onSubscribe(Flow.Subscription newSubscription) {
        Objects.requireNonNull(newSubscription, "subscription");
        if (subscription != null) {
            newSubscription.cancel();
            return;
        }
        subscription = newSubscription;
        subscription.request(1);
    }

    @Override
    public void onNext(List<ByteBuffer> buffers) {
        if (result.isDone()) {
            return;
        }
        long chunkSize = buffers.stream().mapToLong(ByteBuffer::remaining).sum();
        if (chunkSize > maximumBytes - receivedBytes) {
            subscription.cancel();
            result.completeExceptionally(new BodyTooLargeException());
            return;
        }
        for (ByteBuffer buffer : buffers) {
            ByteBuffer copy = buffer.asReadOnlyBuffer();
            byte[] chunk = new byte[copy.remaining()];
            copy.get(chunk);
            body.writeBytes(chunk);
            receivedBytes += chunk.length;
        }
        subscription.request(1);
    }

    @Override
    public void onError(Throwable throwable) {
        result.completeExceptionally(Objects.requireNonNull(throwable, "throwable"));
    }

    @Override
    public void onComplete() {
        result.complete(body.toByteArray());
    }

    public static final class BodyTooLargeException extends IOException {
        public BodyTooLargeException() {
            super("HTTP response body exceeds the configured limit");
        }
    }
}
