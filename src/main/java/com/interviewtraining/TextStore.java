package com.interviewtraining;

import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.function.UnaryOperator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
final class TextStore {
    record Account(String id, String name, String email, String hash, String bio,
                   byte[] picture, String pictureType, byte[] cover, String coverType, boolean coverRemoved,
                   Draft draft) {
        Account withDraft(Draft value) {
            return new Account(id, name, email, hash, bio, picture, pictureType, cover, coverType, coverRemoved, value);
        }
    }
    record DraftInterview(String category, String difficulty, String[] questions) {}
    record Draft(DraftInterview interview, String[] answers, int questionIndex, boolean[] followUpsAsked,
                 Double elapsedMs) {}
    record Speech(int id, String studentId, String type, String format, double duration, Double confidence,
                  Double pace, Double score, String hash, LocalDateTime date, byte[] recording, String feedback) {
        Speech withActivity(LocalDateTime newDate, Double newConfidence) {
            return new Speech(id, studentId, type, format, duration, newConfidence, pace, score,
                    hash, newDate, recording, feedback);
        }
    }
    record Interview(int id, String studentId, String category, String difficulty, String status,
                     JsonNode review, double score, LocalDateTime date) {
        Interview withDate(LocalDateTime newDate) {
            return new Interview(id, studentId, category, difficulty, status, review, score, newDate);
        }
    }
    record Snapshot(Account[] accounts, Speech[] speeches, Interview[] interviews, int nextSpeech, int nextInterview) {}
    private record Header(int version, int accounts, int speeches, int interviews, int nextSpeech, int nextInterview) {}

    private final Path path;
    private final ObjectMapper json;
    private FileChannel lockChannel;
    private FileLock lock;
    private volatile Snapshot state;

    TextStore(ObjectMapper mapper, @Value("${smis.store.path:data/smis.txt}") String filename,
              @Value("${smis.store.import-mysql:false}") boolean importMysql,
              @Value("${DB_HOST:127.0.0.1}") String host, @Value("${DB_PORT:3307}") int port,
              @Value("${DB_DATABASE:db_smis}") String schema, @Value("${DB_USERNAME:}") String username,
              @Value("${DB_PASSWORD:}") String password) {
        path = Path.of(filename).toAbsolutePath().normalize();
        json = mapper.copy().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        json.getFactory().setStreamReadConstraints(StreamReadConstraints.builder().maxStringLength(32 * 1024 * 1024).build());
        try {
            Files.createDirectories(path.getParent());
            lockChannel = FileChannel.open(path.resolveSibling(path.getFileName() + ".lock"),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            lock = lockChannel.tryLock();
            if (lock == null) throw new IOException("Another SMIS instance is using this file.");
            if (Files.notExists(path)) {
                Snapshot initial = importMysql
                        ? LegacyMysqlImport.read(json, host, port, schema, username, password)
                        : new Snapshot(new Account[0], new Speech[0], new Interview[0], 1, 1);
                save(initial);
            }
            state = load();
        } catch (IOException | RuntimeException error) {
            close();
            throw new StorageException("Could not open SMIS text data at " + path + ".", error);
        }
    }

    Snapshot snapshot() {
        return state;
    }

    synchronized Snapshot update(UnaryOperator<Snapshot> change) {
        Snapshot next = change.apply(state);
        if (next != state) {
            save(next);
            state = next;
        }
        return state;
    }

    Account account(String studentId) {
        Snapshot current = state;
        int index = accountIndex(current.accounts(), studentId);
        return index < 0 ? null : current.accounts()[index];
    }

    synchronized Account updateAccount(String studentId, UnaryOperator<Account> change) {
        Snapshot current = state;
        int index = accountIndex(current.accounts(), studentId);
        if (index < 0) throw new NotFoundException("Student not found.");
        Account[] accounts = current.accounts().clone();
        Account updated = change.apply(accounts[index]);
        accounts[index] = updated;
        update(previous -> new Snapshot(accounts, previous.speeches(), previous.interviews(),
                previous.nextSpeech(), previous.nextInterview()));
        return updated;
    }

    static int accountIndex(Account[] accounts, String id) {
        if (id != null) {
            for (int i = 0; i < accounts.length; i++) {
                if (accounts[i].id().equalsIgnoreCase(id)) return i;
            }
        }
        return -1;
    }

    static void requireEmailAvailable(Account[] accounts, String email, String owner) {
        for (Account account : accounts) {
            if (account.email().equalsIgnoreCase(email) && !account.id().equals(owner)) {
                throw new ValidationException("This email address is already registered.");
            }
        }
    }

    static <T> T[] append(T[] records, T record) {
        int count = records.length;
        T[] expanded = Arrays.copyOf(records, count + 1);
        expanded[count] = record;
        return expanded;
    }

    static <T> T[] remove(T[] records, int index) {
        T[] remaining = Arrays.copyOf(records, records.length - 1);
        System.arraycopy(records, index + 1, remaining, index, records.length - index - 1);
        return remaining;
    }

    private Snapshot load() throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(path)) {
            Header header = read(reader, Header.class);
            if (header.version() != 1 || header.accounts() < 0 || header.speeches() < 0
                    || header.interviews() < 0 || header.nextSpeech() < 1 || header.nextInterview() < 1) {
                throw new IOException("Invalid text data header.");
            }
            Account[] accounts = readRows(reader, new Account[Math.min(header.accounts(), 16)], header.accounts(), Account.class);
            Speech[] speeches = readRows(reader, new Speech[Math.min(header.speeches(), 16)], header.speeches(), Speech.class);
            Interview[] interviews = readRows(reader, new Interview[Math.min(header.interviews(), 16)], header.interviews(), Interview.class);
            if (reader.readLine() != null) throw new IOException("Unexpected data after the declared records.");
            for (Account account : accounts) {
                if (account.id() == null || account.email() == null || account.hash() == null || account.name() == null) {
                    throw new IOException("Incomplete student record.");
                }
            }
            int previous = 0;
            for (Speech speech : speeches) {
                if (speech.id() <= previous || speech.date() == null || speech.type() == null
                        || accountIndex(accounts, speech.studentId()) < 0 || speech.id() >= header.nextSpeech()) {
                    throw new IOException("Invalid speech practice record.");
                }
                previous = speech.id();
            }
            previous = 0;
            for (Interview interview : interviews) {
                if (interview.id() <= previous || interview.date() == null || interview.category() == null
                        || interview.status() == null || interview.review() == null || interview.review().isNull()
                        || accountIndex(accounts, interview.studentId()) < 0 || interview.id() >= header.nextInterview()) {
                    throw new IOException("Invalid interview record.");
                }
                previous = interview.id();
            }
            return new Snapshot(accounts, speeches, interviews, header.nextSpeech(), header.nextInterview());
        }
    }

    private <T> T[] readRows(BufferedReader reader, T[] rows, int expected, Class<T> type) throws IOException {
        int count = 0;
        while (count < expected) {
            T row = read(reader, type);
            if (count == rows.length) {
                rows = Arrays.copyOf(rows, count + Math.min(count, expected - count));
            }
            rows[count++] = row;
        }
        return rows;
    }

    private <T> T read(BufferedReader reader, Class<T> type) throws IOException {
        String line = reader.readLine();
        if (line == null) throw new IOException("Text data ended before all declared records were read.");
        T value = json.readValue(line, type);
        if (value == null) throw new IOException("Missing " + type.getSimpleName() + " record.");
        return value;
    }

    private void save(Snapshot snapshot) {
        Path temporary = null;
        try {
            temporary = Files.createTempFile(path.getParent(), ".smis-", ".tmp");
            if (Files.getFileStore(temporary).supportsFileAttributeView("posix")) {
                Files.setPosixFilePermissions(temporary, PosixFilePermissions.fromString("rw-------"));
            }
            try (BufferedWriter writer = Files.newBufferedWriter(temporary)) {
                write(writer, new Header(1, snapshot.accounts().length, snapshot.speeches().length,
                        snapshot.interviews().length, snapshot.nextSpeech(), snapshot.nextInterview()));
                for (Account account : snapshot.accounts()) write(writer, account);
                for (Speech speech : snapshot.speeches()) write(writer, speech);
                for (Interview interview : snapshot.interviews()) write(writer, interview);
            }
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            throw new StorageException("Could not save SMIS text data.", error);
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException cleanupError) {
                    temporary.toFile().deleteOnExit();
                }
            }
        }
    }

    private void write(BufferedWriter writer, Object value) throws IOException {
        writer.write(json.writeValueAsString(value));
        writer.newLine();
    }

    @PreDestroy
    void close() {
        if (lockChannel != null) {
            try {
                lockChannel.close();
            } catch (IOException error) {
                throw new StorageException("Could not close the SMIS data lock.", error);
            }
        }
    }
}
