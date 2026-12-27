package com.shop.product.service;

import com.shop.common.pdf.PdfRenderer;
import com.shop.common.photo.PhotoException;
import com.shop.common.photo.PhotoSanitizer;
import com.shop.common.upload.EvidenceDocumentSanitizer;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class EvidenceDocumentBusyTest {
    private final byte[] pdf = "%PDF-1.4".getBytes(StandardCharsets.US_ASCII);
    private final PdfRenderer renderer = mock(PdfRenderer.class);
    private final PhotoSanitizer photos = mock(PhotoSanitizer.class);
    private final EvidenceDocumentSanitizer documents = new EvidenceDocumentSanitizer(renderer, photos);
    private static final String BUSY = "증빙 문서 처리 서비스를 일시적으로 사용할 수 없습니다. 잠시 뒤 다시 시도해 주세요.";

    @Test
    void rendererBusyAndFollowingRequestKeepServiceMessage() throws Exception {
        when(renderer.enabled()).thenReturn(true);
        when(renderer.render(pdf)).thenThrow(new PdfRenderer.PdfException(PdfRenderer.Reason.BUSY));
        expectBusy();
        expectBusy();
        verify(renderer, times(2)).render(pdf); // 실패 뒤에도 처리 자리를 돌려준다.
    }

    @Test
    void photoBusyKeepsServiceMessage() throws Exception {
        when(renderer.enabled()).thenReturn(true);
        byte[] page = {1};
        when(renderer.render(pdf)).thenReturn(List.of(page));
        when(photos.sanitize(page)).thenThrow(new PhotoException(PhotoException.Reason.BUSY));
        expectBusy();
    }

    @Test
    void occupiedDocumentSlotKeepsServiceMessage() throws Exception {
        when(renderer.enabled()).thenReturn(true);
        when(renderer.render(pdf)).thenAnswer(call -> {
            expectBusy(); // 바깥 요청이 자리를 차지한 동안 들어온 요청
            throw new PdfRenderer.PdfException(PdfRenderer.Reason.BUSY);
        });
        expectBusy();
        verify(renderer).render(pdf);
    }

    @Test
    void brokenDocumentKeepsValidationMessage() throws Exception {
        when(renderer.enabled()).thenReturn(true);
        when(renderer.render(pdf)).thenThrow(new PdfRenderer.PdfException(PdfRenderer.Reason.BROKEN));
        assertThatThrownBy(() -> documents.sanitize(pdf)).isInstanceOf(BusinessException.class)
                .hasMessage("증빙 문서를 안전하게 처리할 수 없습니다. 파일과 처리 서비스 상태를 확인해 주세요.");
    }

    private void expectBusy() {
        assertThatThrownBy(() -> documents.sanitize(pdf)).isInstanceOfSatisfying(BusinessException.class,
                e -> org.assertj.core.api.Assertions.assertThat(e.code()).isEqualTo(ErrorCode.INVALID_REQUEST))
                .hasMessage(BUSY);
    }
}
