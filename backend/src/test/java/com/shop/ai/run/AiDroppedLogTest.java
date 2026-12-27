package com.shop.ai.run;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.answer.Dropped;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 서버가 답에서 뺀 문장의 기록: 시험대에서만 켜지고, 답을 바꾸지 않고, 고객의 글은 적지 않는다 */
class AiDroppedLogTest {

    private static final Map<String, Outcome> READ = Map.of("r1", new Outcome("sales_stat", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 27, 10, 0), List.of(Map.of("netSales", 450_000L)), Map.of("netSales", 450_000L), Map.of(), 1, false));
    private static final Rules ADMIN = new Rules(List.of(), Map.of("netSales", "순매출"), Map.of(), Map.of("sales_stat", "매출"), true);
    private static final String RAW = "{\"text\":\"순매출은 450,000원입니다. 지난달은 777,000원이었습니다. 환불을 모두 처리했습니다.\",\"checkPoints\":[\"재고 888개를 확인하세요.\"]}";

    @TempDir
    Path dir;

    @AfterEach
    void off() { Dropped.to(null); }

    private AiDroppedLog log(String folder, String database) {
        JdbcTemplate db = mock(JdbcTemplate.class);
        when(db.queryForObject(anyString(), any(Class.class))).thenReturn(database);
        return new AiDroppedLog(folder, db, Clock.systemDefaultZone());
    }

    private static AiAnswer read(boolean forAdmin) { return Dropped.during(7, "SALES_ANALYST", forAdmin, () -> AiAnswerReader.read(RAW, "매출은?", READ, ADMIN)); }

    private Path file() { return dir.resolve(AiDroppedLog.FILE); }

    @Test
    @DisplayName("시험대의 DB에서 켜면 뺀 문장마다 검사의 이름과 함께 남고, 보이는 답은 끈 때와 같다. 파일은 본인만 읽는다")
    void writes() throws Exception {
        AiAnswer plain = read(true);
        log(dir.toString(), AiDroppedLog.BENCH);
        assertThat(read(true)).isEqualTo(plain);
        assertThat(plain.text()).contains("450,000원").doesNotContain("777,000", "처리했습니다");
        String all = Files.readString(file());
        assertThat(all.lines()).hasSize(1);
        assertThat(all).contains("\"runId\":7", "SALES_ANALYST", "777,000원", "환불을 모두 처리했습니다", "재고 888개", "Allowed", "Completion").doesNotContain("450,000원");
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file()))).isEqualTo("rw-------");
    }

    @Test
    @DisplayName("DB의 이름이 다르거나, 폴더를 적지 않았거나, 없는 폴더면 켜지지 않는다")
    void onlyOnTheBench() {
        for (String db : new String[]{"shop_big", "shop", "shop_bench2", null}) log(dir.toString(), db);
        log("", AiDroppedLog.BENCH);
        log(dir.resolve("없음").toString(), AiDroppedLog.BENCH);
        log("tmp", AiDroppedLog.BENCH);
        read(true);
        assertThat(file()).doesNotExist();
    }

    @Test
    @DisplayName("고객 도우미는 켜져 있어도 문장 없이 검사의 이름과 수만 남는다. 적지 못해도 답은 나온다")
    void customers() throws Exception {
        AiDroppedLog l = log(dir.toString(), AiDroppedLog.BENCH);
        read(false);
        assertThat(Files.readString(file())).contains("\"count\":3").doesNotContain("777", "888", "처리했습니다", "\"text\"");
        l.write(8, "SALES_ANALYST", List.of(new Dropped.Line("Allowed", "010-1234-5678로 연락하세요.")));
        assertThat(Files.readString(file())).doesNotContain("1234-5678");
        Dropped.to((id, agent, lines) -> { throw new IllegalStateException("디스크 없음"); });
        assertThat(read(true).text()).contains("450,000원");
    }

    @Test
    @DisplayName("회의의 종합에서 버린 줄은 원래 글과 걸린 검사가 함께 남고, 보인 줄은 적지 않는다")
    void synthesis() throws Exception {
        log(dir.toString(), AiDroppedLog.BENCH);
        String raw = "{\"findings\":[{\"text\":\"순매출은 450,000원입니다.\",\"agents\":[\"SALES_ANALYST\"]},{\"text\":\"순매출은 999,000원입니다.\",\"agents\":[\"SALES_ANALYST\"]}],\"actions\":[]}";
        Dropped.begin();
        Dropped.synthesis(raw, MeetingSynthesis.check(raw, "매출은?", List.copyOf(READ.values()), Set.of("SALES_ANALYST"), ADMIN).synthesis());
        Dropped.end(9, "OPERATIONS_MEETING", true);
        assertThat(Files.readString(file())).contains("MeetingSynthesis", "Allowed", "999,000원").doesNotContain("450,000원");
    }
}
