package com.joutio.axon.console;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.axonframework.eventhandling.EventMessage;
import org.axonframework.eventhandling.StreamingEventProcessor;
import org.axonframework.eventhandling.TrackedEventMessage;
import org.axonframework.eventhandling.TrackingToken;
import org.axonframework.eventhandling.deadletter.jpa.JpaDeadLetter;
import org.axonframework.messaging.StreamableMessageSource;
import org.axonframework.messaging.deadletter.Cause;
import org.axonframework.messaging.deadletter.DeadLetter;
import org.axonframework.messaging.deadletter.SequencedDeadLetterProcessor;
import org.axonframework.messaging.deadletter.SequencedDeadLetterQueue;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

/**
 * API interne d'exploitation Axon, consommée par {@code joutio-console} (M2M, jamais ingressed) :
 * lecture des processors, gestion DLQ (retry / delete / clear), cycle de vie (pause / start /
 * reset / split / merge).
 *
 * <p>Le <b>reset</b> exige un processor à l'arrêt (contrainte Axon) : la console orchestre
 * pause → reset → start sur <b>toutes</b> les instances du processor.</p>
 */
@RestController
@RequestMapping("/internal/console")
public class ConsoleController {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_ENTRIES_PER_SEQUENCE = 100;
    private static final int MAX_CAUSE_LENGTH = 500;
    private static final long ACTION_TIMEOUT_SECONDS = 30;
    private static final int MAX_PAYLOAD_LENGTH = 4000;

    private final ConsoleState state;
    private final CommandActivityTracker commandActivityTracker;
    private final ObjectMapper objectMapper;

    public ConsoleController(ConsoleState state, CommandActivityTracker commandActivityTracker,
                             ObjectMapper objectMapper) {
        this.state = state;
        this.commandActivityTracker = commandActivityTracker;
        this.objectMapper = objectMapper;
    }

    // ------------------------------------------------------------------ processors

    @GetMapping("/processors")
    public List<ConsoleSnapshot.ProcessorSnapshot> processors() {
        return state.snapshot().processors();
    }

    @GetMapping("/processors/{processor}")
    public ConsoleSnapshot.ProcessorSnapshot processor(@PathVariable String processor) {
        return state.processor(processor);
    }

    /** Membres du bus gRPC vus par ce pod, avec leurs capacités. */
    @GetMapping("/members")
    public List<ConsoleSnapshot.MemberSnapshot> members() {
        return state.members();
    }

    /** Commandes en vol par type (contenu natif « long-running commands ») — diagnostic seul. */
    @GetMapping("/commands/in-flight")
    public List<CommandActivityTracker.InFlightCommand> inFlightCommands() {
        return commandActivityTracker.snapshot();
    }

    @PostMapping("/processors/{processor}/pause")
    public void pause(@PathVariable String processor) {
        await(streamingProcessor(processor).shutdownAsync(), "pause", processor);
    }

    @PostMapping("/processors/{processor}/start")
    public void start(@PathVariable String processor) {
        streamingProcessor(processor).start();
    }

    @PostMapping("/processors/{processor}/reset")
    public ResetResponse reset(@PathVariable String processor, @RequestBody ResetRequest request) {
        StreamingEventProcessor streaming = streamingProcessor(processor);
        if (streaming.isRunning()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Processor must be paused before a reset: " + processor);
        }
        if (!streaming.supportsReset()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Processor does not support reset: " + processor);
        }
        String position = request.position() == null ? "TAIL" : request.position().toUpperCase(Locale.ROOT);
        Function<StreamableMessageSource<TrackedEventMessage<?>>, TrackingToken> tokenSupplier = switch (position) {
            case "TAIL" -> StreamableMessageSource::createTailToken;
            case "HEAD" -> StreamableMessageSource::createHeadToken;
            case "INSTANT" -> {
                if (request.instant() == null) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "instant is required when position=INSTANT");
                }
                yield source -> source.createTokenAt(request.instant());
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unknown position (expected TAIL, HEAD or INSTANT): " + request.position());
        };
        streaming.resetTokens(tokenSupplier);
        return new ResetResponse(true, position, request.instant());
    }

    @PostMapping("/processors/{processor}/segments/{segmentId}/split")
    public SegmentActionResponse split(@PathVariable String processor, @PathVariable int segmentId) {
        boolean executed = await(streamingProcessor(processor).splitSegment(segmentId), "split", processor);
        return new SegmentActionResponse(executed);
    }

    @PostMapping("/processors/{processor}/segments/{segmentId}/merge")
    public SegmentActionResponse merge(@PathVariable String processor, @PathVariable int segmentId) {
        boolean executed = await(streamingProcessor(processor).mergeSegment(segmentId), "merge", processor);
        return new SegmentActionResponse(executed);
    }

    /**
     * Libère un segment tenu par ce pod : un autre pod le réclame au tour suivant (le pod qui le libère ne le
     * reprend pas avant deux intervalles de claim).
     */
    @PostMapping("/processors/{processor}/segments/{segmentId}/release")
    public SegmentActionResponse release(@PathVariable String processor, @PathVariable int segmentId) {
        StreamingEventProcessor streaming = streamingProcessor(processor);
        if (!streaming.processingStatus().containsKey(segmentId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Segment " + segmentId + " is not processed by this instance: " + processor);
        }
        streaming.releaseSegment(segmentId);
        return new SegmentActionResponse(true);
    }

    // ------------------------------------------------------------------ dead-letter queue

    @GetMapping("/dlq/{group}")
    public DlqPage dlq(@PathVariable String group,
                       @RequestParam(name = "page", defaultValue = "0") int page,
                       @RequestParam(name = "size", defaultValue = "20") int size,
                       @RequestParam(name = "cause", required = false) String cause,
                       @RequestParam(name = "enqueuedBefore", required = false) Instant enqueuedBefore,
                       @RequestParam(name = "minAttempts", required = false) Integer minAttempts) {
        int safeSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        int safePage = Math.max(0, page);
        DlqFilter filter = new DlqFilter(cause, enqueuedBefore, minAttempts);
        SequencedDeadLetterQueue<EventMessage<?>> queue = deadLetterQueue(group);
        List<DlqSequence> sequences = new ArrayList<>();
        long skip = (long) safePage * safeSize;
        long matching = 0;
        for (Iterable<DeadLetter<? extends EventMessage<?>>> sequence : queue.deadLetters()) {
            DeadLetter<? extends EventMessage<?>> first = first(sequence);
            if (first == null || !filter.test(first)) {
                continue;
            }
            if (matching++ >= skip && sequences.size() < safeSize) {
                sequences.add(toSequence(sequence));
            }
        }
        return new DlqPage(safePage, safeSize, queue.amountOfSequences(), queue.size(), matching, sequences);
    }

    /**
     * Rejoue toutes les séquences, ou celles dont le premier message correspond aux filtres : une tentative par
     * séquence (une séquence en échec repart en fin de file).
     */
    @PostMapping("/dlq/{group}/retry")
    public BulkRetryResponse retryAll(@PathVariable String group,
                                      @RequestParam(name = "cause", required = false) String cause,
                                      @RequestParam(name = "enqueuedBefore", required = false) Instant enqueuedBefore,
                                      @RequestParam(name = "minAttempts", required = false) Integer minAttempts) {
        SequencedDeadLetterQueue<EventMessage<?>> queue = deadLetterQueue(group);
        SequencedDeadLetterProcessor<EventMessage<?>> processor = deadLetterProcessor(group);
        DlqFilter filter = new DlqFilter(cause, enqueuedBefore, minAttempts);
        long attempts = queue.amountOfSequences();
        int processed = 0;
        for (long attempt = 0; attempt < attempts; attempt++) {
            if (processor.process(filter::test)) {
                processed++;
            }
        }
        return new BulkRetryResponse(attempts, processed, queue.amountOfSequences());
    }

    @PostMapping("/dlq/{group}/sequences/{sequenceId}/retry")
    public RetryResponse retry(@PathVariable String group, @PathVariable String sequenceId) {
        deadLetterQueue(group);
        SequencedDeadLetterProcessor<EventMessage<?>> processor = deadLetterProcessor(group);
        boolean processed = processor.process(letter -> sequenceKey(letter).equals(sequenceId));
        return new RetryResponse(processed);
    }

    @DeleteMapping("/dlq/{group}/sequences/{sequenceId}")
    public DeleteResponse delete(@PathVariable String group, @PathVariable String sequenceId) {
        SequencedDeadLetterQueue<EventMessage<?>> queue = deadLetterQueue(group);
        List<DeadLetter<? extends EventMessage<?>>> toEvict = null;
        for (Iterable<DeadLetter<? extends EventMessage<?>>> sequence : queue.deadLetters()) {
            List<DeadLetter<? extends EventMessage<?>>> letters = new ArrayList<>();
            sequence.forEach(letters::add);
            if (!letters.isEmpty() && sequenceKey(letters.get(0)).equals(sequenceId)) {
                toEvict = letters;
                break;
            }
        }
        if (toEvict == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Unknown dead-letter sequence: " + sequenceId);
        }
        toEvict.forEach(queue::evict);
        return new DeleteResponse(toEvict.size());
    }

    @PostMapping("/dlq/{group}/clear")
    public ClearResponse clear(@PathVariable String group) {
        deadLetterQueue(group).clear();
        return new ClearResponse(true);
    }

    // ------------------------------------------------------------------ helpers

    private StreamingEventProcessor streamingProcessor(String name) {
        return state.eventProcessing().eventProcessor(name, StreamingEventProcessor.class)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Unknown streaming processor: " + name));
    }

    private SequencedDeadLetterProcessor<EventMessage<?>> deadLetterProcessor(String group) {
        return state.eventProcessing()
                .sequencedDeadLetterProcessor(group)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No dead-letter processor for group: " + group));
    }

    private static DeadLetter<? extends EventMessage<?>> first(Iterable<DeadLetter<? extends EventMessage<?>>> sequence) {
        var iterator = sequence.iterator();
        return iterator.hasNext() ? iterator.next() : null;
    }

    private SequencedDeadLetterQueue<EventMessage<?>> deadLetterQueue(String group) {
        return state.deadLetterQueue(group)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No dead-letter queue for processing group: " + group));
    }

    private DlqSequence toSequence(Iterable<DeadLetter<? extends EventMessage<?>>> sequence) {
        List<DlqEntry> entries = new ArrayList<>();
        String sequenceId = null;
        long total = 0;
        boolean truncated = false;
        for (DeadLetter<? extends EventMessage<?>> letter : sequence) {
            total++;
            if (sequenceId == null) {
                sequenceId = sequenceKey(letter);
            }
            if (entries.size() >= MAX_ENTRIES_PER_SEQUENCE) {
                truncated = true;
                continue;
            }
            entries.add(toEntry(letter));
        }
        return new DlqSequence(sequenceId, total, truncated, entries);
    }

    private DlqEntry toEntry(DeadLetter<? extends EventMessage<?>> letter) {
        EventMessage<?> message = letter.message();
        Cause cause = letter.cause().orElse(null);
        return new DlqEntry(
                message.getIdentifier(),
                letter instanceof JpaDeadLetter<?> jpa ? jpa.getIndex() : null,
                message.getPayloadType() != null ? message.getPayloadType().getName() : null,
                cause != null ? cause.type() : null,
                cause != null ? truncate(cause.message()) : null,
                letter.enqueuedAt(),
                letter.lastTouched(),
                message.getTimestamp(),
                DeadLetterAttempts.of(letter),
                payload(message),
                metadata(message));
    }

    private String payload(EventMessage<?> message) {
        try {
            String json = objectMapper.writeValueAsString(message.getPayload());
            return json.length() <= MAX_PAYLOAD_LENGTH ? json : json.substring(0, MAX_PAYLOAD_LENGTH) + "…";
        } catch (JsonProcessingException | RuntimeException exception) {
            return null;
        }
    }

    private static Map<String, String> metadata(EventMessage<?> message) {
        Map<String, String> metadata = new TreeMap<>();
        message.getMetaData().forEach((key, value) -> metadata.put(key, value == null ? null : truncate(value.toString())));
        return metadata;
    }

    private static String sequenceKey(DeadLetter<? extends EventMessage<?>> letter) {
        return letter instanceof JpaDeadLetter<?> jpa
                ? jpa.getSequenceIdentifier()
                : letter.message().getIdentifier();
    }

    private static String truncate(String value) {
        if (value == null || value.length() <= MAX_CAUSE_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_CAUSE_LENGTH) + "…";
    }

    private static <T> T await(CompletableFuture<T> future, String action, String processor) {
        try {
            return future.get(ACTION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException exception) {
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT,
                    "Timed out while trying to " + action + " processor: " + processor);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Interrupted while trying to " + action + " processor: " + processor);
        } catch (ExecutionException exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Could not " + action + " processor " + processor + ": " + exception.getCause());
        }
    }

    // ------------------------------------------------------------------ contracts

    public record ResetRequest(String position, Instant instant) {
    }

    public record ResetResponse(boolean reset, String position, Instant instant) {
    }

    public record SegmentActionResponse(boolean executed) {
    }

    /**
     * {@code totalSequences} et {@code totalSize} comptent toute la file ; {@code matchingSequences}, les séquences
     * retenues par les filtres.
     */
    public record DlqPage(int page, int size, long totalSequences, long totalSize, long matchingSequences,
                          List<DlqSequence> sequences) {
    }

    public record DlqSequence(String sequenceId, long size, boolean truncated, List<DlqEntry> entries) {
    }

    /** {@code payload} : JSON tronqué ; {@code attempts} : traitements en échec (0 si placé derrière un échec). */
    public record DlqEntry(String id, Long index, String payloadType, String causeType, String causeMessage,
                           Instant enqueuedAt, Instant lastTouched, Instant eventTimestamp, int attempts,
                           String payload, Map<String, String> metadata) {
    }

    /** Filtre d'une séquence, appliqué à son premier message (celui qui bloque la séquence). */
    record DlqFilter(String cause, Instant enqueuedBefore, Integer minAttempts) {

        boolean test(DeadLetter<? extends EventMessage<?>> letter) {
            if (cause != null && !cause.isBlank()) {
                String needle = cause.toLowerCase(Locale.ROOT);
                Cause letterCause = letter.cause().orElse(null);
                String haystack = letterCause == null ? ""
                        : (letterCause.type() + " " + letterCause.message()).toLowerCase(Locale.ROOT);
                if (!haystack.contains(needle)) {
                    return false;
                }
            }
            if (enqueuedBefore != null && !letter.enqueuedAt().isBefore(enqueuedBefore)) {
                return false;
            }
            return minAttempts == null || DeadLetterAttempts.of(letter) >= minAttempts;
        }
    }

    public record BulkRetryResponse(long attempted, int processed, long remainingSequences) {
    }

    public record RetryResponse(boolean processed) {
    }

    public record DeleteResponse(int deleted) {
    }

    public record ClearResponse(boolean cleared) {
    }
}
