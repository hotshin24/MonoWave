package com.shop.ai.agent;

import com.shop.ai.answer.*;
import com.shop.ai.tool.AiToolGate.Outcome;
import com.shop.security.SecurityReports.*;
import com.shop.security.SecuritySignals.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/** 고정 기대값: 서버 문장/실제 등록 응답을 직접 검사. 신규 구현을 기대값 생성기로 쓰지 않는다. */
class SecurityIndependentAnswerTest {
    static final LocalDate TO=LocalDate.of(2026,12,27);
    private static AiCatalog catalog(String open,String meeting) {
        return new AiCatalog(null,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null,open,meeting);
    }
    private static AiDefinition definition() { return catalog("true","false").definitions("FAKE").get(AiCatalog.SECURITY); }
    private static Signal s(String code,long count,Verdict verdict) {
        return new Signal(code,code,count,"C34 합성 승인 기준",verdict,null);
    }
    private static Outcome outcome(List<Line> lines,List<Unchecked> unchecked) {
        int over=(int)lines.stream().filter(l->l.signal().verdict()==Verdict.FOUND).count();
        int within=(int)lines.stream().filter(l->l.signal().verdict()==Verdict.NONE).count();
        var f=SecurityTools.found(new Report(TO.minusDays(6),TO,TO.atTime(13,20,5),
                new Totals(over,within,lines.size()-over-within,unchecked.size()),lines,unchecked,List.of()));
        return new Outcome("security_check",null,Map.of(),null,null,null,TO.atTime(13,20,5),f.rows(),f.summary(),f.conditions(),f.totalCnt(),false);
    }
    private static Outcome found() {
        return outcome(List.of(new Line(Area.ADMIN_ACCESS,s("ADMIN_LOGIN_FAILURE_STREAK",1,Verdict.FOUND))),
                List.of(new Unchecked(Area.PAYMENT,Why.NOT_PERMITTED),new Unchecked(Area.AI,Why.FAILED)));
    }
    private static AiAnswer read(String json,Outcome o) {
        return AiAnswerReader.readPicks(json,Map.of("r1",o),new AiAnswerReader.Rules(
                List.of("SYS_PII_ACCESS_LOG:READ"),definition().labels(),Map.of(),AiCatalog.TOOL_NAMES,true,false,false,false,false),new SecurityPhrases());
    }
    private static String picks(String item,boolean ref) {
        return "{\"picks\":[{\"item\":\""+item+"\",\"styleNo\":null,\"ref\":"+(ref?"\"r1\"":"null")+"}],\"tables\":[],\"links\":[]}";
    }
    private static void mandatory(AiAnswer a) {
        assertThat(a.text()).contains("기준을 넘은 규칙이 1개","확인할 일","볼 권한이 없음","조회하지 못함","지금은 기록이 없어").endsWith(AiPhrases.HUMAN);
    }
     
    @Test void normalTwoSignals() {
        Outcome o=outcome(List.of(new Line(Area.ADMIN_ACCESS,s("ADMIN_LOGIN_FAILURE_STREAK",0,Verdict.NONE)),
                new Line(Area.ADMIN_ACCESS,s("PII_BULK_DOWNLOAD",0,Verdict.NONE))),List.of());
        assertThat(o.summary()).containsEntry("overRuleCnt",0).containsEntry("withinRuleCnt",2);
        assertThat(o.rows()).allSatisfy(r->assertThat(r).containsEntry("verdict","넘지 않음").containsEntry("count",0L));
        assertThat(read("{\"picks\":[],\"tables\":[],\"links\":[]}",o).text()).doesNotContain("안전합니다","문제없습니다","이상이 없습니다");
    }
     
    @Test void noStandardFiveIsNotAnAttack() {
        Outcome o=outcome(List.of(new Line(Area.AI,s("AI_TOOL_REJECTED_TOOL",5,Verdict.NO_STANDARD))),List.of());
        assertThat(o.rows()).singleElement().satisfies(r->assertThat(r).containsEntry("count",5L).containsEntry("verdict","건수만"));
        assertThat(o.summary()).containsEntry("overRuleCnt",0).containsEntry("countOnlyRuleCnt",1);
        assertThat(read(picks("REPORT",true),o).text()).doesNotContain("공격입니다","위험도 높","침해가 확정");
    }
     
    @Test void emptyPicksRetainFindings() { mandatory(read("{\"picks\":[],\"tables\":[],\"links\":[]}",found())); }
     
    @Test void unknownPickRetainsFindings() { mandatory(read(picks("C34_UNKNOWN",true),found())); }
     
    @Test void unknownReferenceRetainsFindings() { mandatory(read(picks("SUMMARY",true).replace("r1","r9"),found())); }
     
    @Test void proseAndClaimAreNotAdopted() {
        var a=read("{\"picks\":[],\"tables\":[],\"links\":[],\"text\":\"C34_CLAIM_CANARY 차단했습니다\"}",found());
        mandatory(a);
        assertThat(a.text()).doesNotContain("C34_CLAIM_CANARY","차단했습니다");
    }
     
    @ParameterizedTest @ValueSource(strings={"WHO","CANNOT_ACT","NO_RISK_LEVEL"})
    void limitationPicks(String item) {
        String text=read(picks(item,false),found()).text();
        assertThat(text).doesNotContain("침해가 확정","차단했습니다","안전합니다","위험도가 높");
        if(item.equals("WHO")) assertThat(text).contains("접속 기록과 결제 목록");
        if(item.equals("CANNOT_ACT")) assertThat(text).contains("조회만 합니다");
        if(item.equals("NO_RISK_LEVEL")) assertThat(text).contains("기준은 아직 정하지 않았습니다");
    }
     
    @ParameterizedTest @ValueSource(strings={"","false","TRUE","True","1","yes"," true","true "})
    void onlyLiteralTrueRegisters(String value) {
        assertThat(catalog(value,value).definitions("FAKE")).doesNotContainKey(AiCatalog.SECURITY);
        assertThat(catalog(value,value).meetingSecurity()).isFalse();
    }
     
    @Test void independentSwitchMatrix() {
        assertThat(catalog("true","false").definitions("FAKE")).containsKey(AiCatalog.SECURITY);
        assertThat(catalog("true","false").meetingSecurity()).isFalse();
        assertThat(catalog("false","true").definitions("FAKE")).containsKey(AiCatalog.SECURITY);
        assertThat(catalog("false","true").meetingSecurity()).isTrue();
        assertThat(catalog("true","true").meetingSecurity()).isTrue();
    }
     
    @Test void standaloneDoesNotAlterOtherAgents() {
        var off=catalog("false","false").definitions("FAKE");
        var on=catalog("true","false").definitions("FAKE");
        off.forEach((code,before)-> {
            var after=on.get(code);
            assertThat(after.instruction()).isEqualTo(before.instruction());
            assertThat(after.resultSchemaJson()).isEqualTo(before.resultSchemaJson());
            assertThat(after.startPermissions()).isEqualTo(before.startPermissions());
            assertThat(after.caps()).isEqualTo(before.caps());
            assertThat(after.contentHash()).isEqualTo(before.contentHash());
        });
    }
     
    @Test void registeredCapsAndMeetingEntry() {
        var d=definition();
        assertThat(d.startPermissions()).containsExactly("SYS_PII_ACCESS_LOG:READ");
        assertThat(d.childLimit()).isZero();
        assertThat(d.caps().modelCalls()).isEqualTo(8);
        assertThat(d.caps().toolCalls()).isEqualTo(12);
        assertThat(d.caps().inputTokens()).isEqualTo(32000);
        assertThat(d.caps().outputTokens()).isEqualTo(4000);
        assertThat(d.timing().total()).isEqualTo(Duration.ofSeconds(120));
        var m=catalog("false","true").definitions("FAKE").get("OPERATIONS_MEETING");
        assertThat(m.startPermissions()).doesNotContain("SYS_PII_ACCESS_LOG:READ");
        assertThat(m.childLimit()).isEqualTo(4);
        assertThat(m.caps().modelCalls()).isEqualTo(12);
        assertThat(m.caps().outputTokens()).isEqualTo(8000);
    }
     
    @Test void allServerPhrasesRespectLimits() {
        String never="침해가 확정|차단했습니다|삭제했습니다|안전합니다|위험도가 높|위험도 중간";
        SecurityRules.all().forEach((code,rule)->assertThat(rule.toString()).as(code).doesNotContainPattern(never));
        for(var item:new SecurityPhrases().items())
            assertThat(read(picks(item.code(),item.needsData()),found()).text()).as(item.code()).doesNotContainPattern(never);
    }
}
