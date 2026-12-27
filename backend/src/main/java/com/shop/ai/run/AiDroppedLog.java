package com.shop.ai.run;

import com.shop.ai.answer.Dropped;
import com.shop.ai.engine.AiPhoneNumber;
import com.shop.ai.engine.AiPrivateText;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 시험대에서만 켜는 기록: 서버가 답에서 뺀 문장과 뺀 검사의 이름을 정한 폴더의 파일 한 개에 적는다.
 * 설정을 켜도 연결된 DB의 이름이 {@link #BENCH}가 아니면 켜지지 않는다: 사이트의 서버에는 남지 않는다. DB와 일반 로그에는 적지 않는다.
 */
@Component
class AiDroppedLog implements Dropped.Sink {

    static final String BENCH = "shop_bench", FILE = "ai_dropped.jsonl";
    private static final Logger log = LoggerFactory.getLogger(AiDroppedLog.class);

    private final Path file;
    private final Clock clock;

    AiDroppedLog(@Value("${shop.ai.dropped-log-dir:}") String dir, JdbcTemplate db, Clock clock) {
        this.clock = clock;
        this.file = dir.isBlank() ? null : open(dir.strip(), db.queryForObject("SELECT DATABASE()", String.class));
        if (file != null) Dropped.to(this);
    }

    /** @return 적을 파일. 켤 수 없으면 null */
    static Path open(String dir, String database) {
        Path d = Path.of(dir);
        if (!BENCH.equals(database) || !d.isAbsolute() || !Files.isDirectory(d)) {
            log.warn("AI가 뺀 문장의 기록을 켜지 않음: 시험대의 DB가 아니거나 폴더가 없음");
            return null;
        }
        log.info("AI가 뺀 문장의 기록을 켬 (시험대)");
        return d.resolve(FILE);
    }

    @Override
    public synchronized void write(long runId, String agent, List<Dropped.Line> lines) {
        List<Map<String, Object>> l = new ArrayList<>();
        for (Dropped.Line x : lines) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("check", x.check());
            if (x.text() != null) m.put("text", AiPrivateText.hide(AiPhoneNumber.hide(x.text())));
            l.add(m);
        }
        Map<String, Object> all = new LinkedHashMap<>();
        all.put("at", LocalDateTime.now(clock).toString());
        all.put("runId", runId);
        all.put("agent", agent);
        all.put("count", lines.size());
        all.put("dropped", l);
        try {
            if (!Files.exists(file)) Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            Files.writeString(file, AiRunStore.JSON.writeValueAsString(all) + "\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @PreDestroy
    void close() { if (file != null) Dropped.to(null); }
}
