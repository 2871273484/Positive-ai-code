package com.xr.positiveaicode.stream;

import com.xr.positiveaicode.exception.BusinessException;
import com.xr.positiveaicode.exception.ErrorCode;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RStream;
import org.redisson.api.RedissonClient;
import org.redisson.api.StreamMessageId;
import org.redisson.api.stream.StreamAddArgs;
import org.redisson.api.stream.StreamCreateGroupArgs;
import org.redisson.api.stream.StreamReadGroupArgs;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 创建 / 生成入口的 Redis Stream 排队门闸。
 * 请求先入队，拿到执行名额后再走原来的创建和生成逻辑。
 */
@Component
@Slf4j
public class CodeGenStreamGate {

    private static final String STREAM_KEY = "codegen:entry";
    private static final String GROUP_NAME = "codegen-worker";
    private static final String FIELD_REQUEST_ID = "requestId";

    @Value("${code.gen.consumer-concurrency:8}")
    private int consumerConcurrency;

    @Resource
    private RedissonClient redissonClient;

    private final ConcurrentHashMap<String, Ticket> tickets = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private ExecutorService workers;
    private RStream<String, String> stream;

    @PostConstruct
    public void start() {
        stream = redissonClient.getStream(STREAM_KEY, StringCodec.INSTANCE);
        ensureGroup();
        int workerCount = Math.max(consumerConcurrency, 1);
        workers = Executors.newFixedThreadPool(workerCount, runnable -> {
            Thread thread = new Thread(runnable);
            thread.setName("codegen-stream-worker");
            thread.setDaemon(true);
            return thread;
        });
        running.set(true);
        for (int i = 0; i < workerCount; i++) {
            String consumerName = "worker-" + i;
            workers.submit(() -> consumeLoop(consumerName));
        }
        log.info("Redis Stream 入口门闸已启动, concurrency={}", workerCount);
    }

    @PreDestroy
    public void stop() {
        running.set(false);
        if (workers != null) {
            workers.shutdownNow();
        }
    }

    public Ticket enqueue() {
        String requestId = UUID.randomUUID().toString();
        Ticket ticket = new Ticket(requestId);
        tickets.put(requestId, ticket);
        try {
            stream.add(StreamAddArgs.entries(Map.of(FIELD_REQUEST_ID, requestId)));
            return ticket;
        } catch (Exception e) {
            tickets.remove(requestId);
            log.error("入口任务入队失败, requestId={}", requestId, e);
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "任务提交失败，请稍后重试");
        }
    }

    public void leave(Ticket ticket) {
        if (ticket == null) {
            return;
        }
        ticket.finished.countDown();
        tickets.remove(ticket.requestId);
    }

    private void consumeLoop(String consumerName) {
        while (running.get() && !Thread.currentThread().isInterrupted()) {
            try {
                Map<StreamMessageId, Map<String, String>> messages = stream.readGroup(
                        GROUP_NAME,
                        consumerName,
                        StreamReadGroupArgs.neverDelivered().count(1).timeout(Duration.ofSeconds(2))
                );
                if (messages == null || messages.isEmpty()) {
                    continue;
                }
                for (Map.Entry<StreamMessageId, Map<String, String>> entry : messages.entrySet()) {
                    handleMessage(entry.getKey(), entry.getValue());
                }
            } catch (Exception e) {
                if (running.get()) {
                    log.error("Redis Stream 消费失败, consumer={}", consumerName, e);
                    sleepQuietly(500L);
                }
            }
        }
    }

    private void handleMessage(StreamMessageId messageId, Map<String, String> body) {
        String requestId = body == null ? null : body.get(FIELD_REQUEST_ID);
        Ticket ticket = requestId == null ? null : tickets.get(requestId);
        try {
            if (ticket == null || ticket.cancelled.get()) {
                return;
            }
            ticket.admitted.complete(null);
            boolean finished = ticket.finished.await(25, TimeUnit.MINUTES);
            if (!finished) {
                log.warn("入口任务等待执行结束超时, requestId={}", requestId);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            try {
                stream.ack(GROUP_NAME, messageId);
            } catch (Exception e) {
                log.error("入口任务确认失败, requestId={}", requestId, e);
            }
        }
    }

    private void ensureGroup() {
        try {
            stream.createGroup(StreamCreateGroupArgs.name(GROUP_NAME).makeStream().id(StreamMessageId.ALL));
        } catch (Exception e) {
            String message = e.getMessage() == null ? "" : e.getMessage();
            if (!message.contains("BUSYGROUP")) {
                throw e;
            }
        }
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public static final class Ticket {
        private final String requestId;
        private final CompletableFuture<Void> admitted = new CompletableFuture<>();
        private final CountDownLatch finished = new CountDownLatch(1);
        private final AtomicBoolean cancelled = new AtomicBoolean(false);

        private Ticket(String requestId) {
            this.requestId = requestId;
        }

        public CompletableFuture<Void> admittedFuture() {
            return admitted;
        }

        public void awaitAdmission(long timeout, TimeUnit unit) {
            try {
                admitted.get(timeout, unit);
            } catch (Exception e) {
                cancelled.set(true);
                admitted.completeExceptionally(e);
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "排队超时，请稍后重试");
            }
        }

        public void cancel() {
            cancelled.set(true);
            admitted.completeExceptionally(new BusinessException(ErrorCode.OPERATION_ERROR, "请求已取消"));
        }
    }
}
