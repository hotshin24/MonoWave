package com.shop.ai.run;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 비용의 문이 업체로 넘기기 전에 보는 개인정보 규칙. 규칙을 옮겨 적지 않고 문의 파일을 그대로 부른다: 옮겨 적으면 한쪽만 바뀐다.
 * 12-27에 시뮬레이터와 상품 찾기가 도구 설명의 최대값 100000000 때문에 첫 호출부터 막혔다. 규칙을 대 보지 않은 시험은 모두 통과했다.
 */
final class DoorRule {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path GATE = gateResource();

    private static Path gateResource() {
        try {
            var resource = DoorRule.class.getResource("/ai_vc/paid_gate.mjs");
            if (resource == null) throw new IllegalStateException("없는 오프라인 개인정보 검사 자원");
            return Path.of(resource.toURI());
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException("검사 자원 경로가 올바르지 않음", e);
        }
    }

    private DoorRule() {}

    /** @return 본문마다 걸린 것의 이름(전화번호, 이메일, 카드번호). 비면 지나간다 */
    static List<String> caught(List<?> bodies) throws Exception {
        assertThat(GATE).as("문의 규칙 파일").exists();
        Path in = Files.createTempFile("door", ".jsonl");
        try {
            Files.write(in, bodies.stream().map(b -> b instanceof JsonNode n ? n.toString() : JSON.writeValueAsString(b)).toList(), StandardCharsets.UTF_8);
            // 문의 파일은 첫 인자가 자기 자신이면 문을 켜므로 자료를 앞에 둔다
            String js = "const [f, g] = process.argv.slice(-2); const { personal } = await import((await import('node:url')).pathToFileURL(g).href);"
                    + "for (const l of (await import('node:fs')).readFileSync(f, 'utf8').split('\\n').filter(Boolean)) console.log('=' + personal(JSON.parse(l)).join(','));";
            Process p = new ProcessBuilder("node", "--input-type=module", "-e", js, "--", in.toString(), GATE.toRealPath().toString()).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(p.waitFor()).as(out).isZero();
            List<String> l = new ArrayList<>(out.lines().filter(x -> x.startsWith("=")).map(x -> x.substring(1)).toList());
            assertThat(l).as(out).hasSameSizeAs(bodies);
            return l;
        } finally {
            Files.deleteIfExists(in);
        }
    }

    static void passes(String what, List<?> bodies) throws Exception { assertThat(caught(bodies)).as(what).isNotEmpty().containsOnly(""); }
}
