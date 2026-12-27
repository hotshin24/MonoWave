package com.shop.ai.run;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * 업체의 문에 가짜 업체를 붙여 연습한 시간. 그때 접수한 실행은 업체가 ANTHROPIC으로 적혀 있어도 외부 AI를 부르지 않았으므로 화면에서 테스트 모델로 보인다.
 * 보이는 셈에만 쓴다. 비용 상한, 횟수, 하루 예산, 고객 공개와 사진 잠금은 이것을 읽지 않는다: 시간을 잘못 적어도 상한은 그대로다. 저장한 기록은 고치지 않는다.
 * 접수 시각(한국 시각)으로 가르고 시작은 넣고 끝은 뺀다. 비용을 부모가 맡는 자식은 부모의 접수 시각을 따른다.
 * 값은 "2026-12-27T16:54:00~2026-12-27T16:55:00"을 쉼표로 잇는다. 비면 아무것도 바꾸지 않고, 틀리면 서버가 켜지지 않는다: 조용히 넘기면 연습이 다시 실제로 보인다.
 */
@Component
public class AiPracticePeriods {

    /** from 이상 until 미만 */
    public record Period(LocalDateTime from, LocalDateTime until) {}

    private static final Logger log = LoggerFactory.getLogger(AiPracticePeriods.class);
    /** 하루를 통째로 적는 실수를 막는다 */
    private static final Duration MAX = Duration.ofHours(1);

    private final List<Period> list;
    private final AiUsageMapper usage;

    @Autowired
    public AiPracticePeriods(@Value("${shop.ai.practice-periods:}") String value, AiUsageMapper usage) {
        this.list = parse(value);
        this.usage = usage;
    }

    /** 연습이 없는 것 */
    public static AiPracticePeriods none() { return new AiPracticePeriods("", null); }

    /** 조회에 넘기는 구간 */
    public List<Period> list() { return list; }

    /** 화면에 테스트 모델로 보일 실행인가 @param acceptedAt 비용을 맡은 실행의 접수 시각 */
    public boolean fake(Object vendorCd, LocalDateTime acceptedAt) {
        return "FAKE".equals(vendorCd) || acceptedAt != null && list.stream().anyMatch(p -> !acceptedAt.isBefore(p.from()) && acceptedAt.isBefore(p.until()));
    }

    /** 문의 기록과 맞춰 볼 수 있게 구간마다의 건수를 남긴다 */
    @EventListener(ApplicationReadyEvent.class)
    void report() {
        for (Period p : list) log.info("AI 연습 시간 {} ~ {}: 업체로 적힌 실행 {}건을 화면에서 테스트 모델로 보입니다. 비용 상한에는 그대로 듭니다", p.from(), p.until(), usage.countVendorRuns(p.from(), p.until()));
    }

    private static List<Period> parse(String value) {
        List<Period> out = new ArrayList<>();
        if (value == null || value.isBlank()) return List.of();
        for (String part : value.split(",", -1)) {
            String[] two = part.strip().split("~", -1);
            if (two.length != 2) throw wrong(part, "시작~끝이 아님");
            Period p;
            try {
                p = new Period(LocalDateTime.parse(two[0].strip()), LocalDateTime.parse(two[1].strip()));
            } catch (DateTimeParseException e) {
                throw wrong(part, "시각을 읽을 수 없음");
            }
            if (!p.from().isBefore(p.until())) throw wrong(part, "끝이 시작보다 뒤가 아님");
            if (Duration.between(p.from(), p.until()).compareTo(MAX) > 0) throw wrong(part, "한 구간이 1시간을 넘음");
            out.add(p);
        }
        return List.copyOf(out);
    }

    private static IllegalStateException wrong(String part, String why) {
        return new IllegalStateException("shop.ai.practice-periods가 틀립니다 (" + why + "): \"" + part.strip() + "\". 예: 2026-12-27T16:54:00~2026-12-27T16:55:00");
    }
}
