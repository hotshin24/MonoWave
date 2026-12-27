package com.shop.ai.run;

import com.shop.ai.answer.AiAnswer;

 
final class AiBodyAnswer {
    static final String KO = "몸이나 건강 이야기는 AI에 보내지 않고, 말씀하신 상품 조건으로만 찾았어요.", EN = "I didn't send your body or health details to the AI. I searched only with the product filters you gave.";

    private AiBodyAnswer() {}

    static AiAnswer of(AiAnswer a, String question) {
        String first = question.equals(AiRunService.BODY_KO) ? KO : EN;
        return new AiAnswer(first + "\n" + a.text(), a.tables(), a.links(), a.checkPoints(), a.drafts(), a.products(), a.sources(), a.missingParts(), a.search(), null, null, null, null, a.outfit(), null, null, a.execution(), null, a.origin());
    }
}
