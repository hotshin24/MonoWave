package com.shop.admin;

import com.shop.admin.home.*;
import com.shop.admin.query.*;
import com.shop.admin.service.AdminAuthorization;
import com.shop.product.service.*;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class HomeTodoCountProjectionTest {
    @Test void todoCountsKeepFiltersAndAvoidLoadingLists() {
        var auth = mock(AdminAuthorization.class);
        var moves = mock(AdminStockMoveQueryService.class);
        var styles = mock(StyleAdminService.class);
        var prices = mock(PriceChangeService.class);
        var queries = mock(AdminQueryService.class);
        var returns = mock(com.shop.claim.service.ReturnListService.class);
        when(auth.permissions(7)).thenReturn(List.of("ORD_ORDER:READ", "PRD_STYLE:READ", "PRD_PRICE_CHANGE:READ"));
        var transfer = new AdminStockMoveQueryService.TransferSearch(null, null, null, null, null, null, null, false, false, true);
        var inspection = new StyleAdminService.Search(null, null, null, "REVIEW_REQUESTED", null, null, null);
        var revision = new StyleAdminService.Search(null, null, null, "MODIFICATION_REQUESTED", null, null, null);
        when(moves.countTransfers(transfer, List.of(-1L))).thenReturn(11L);
        when(styles.count(7, inspection)).thenReturn(12L);
        when(styles.count(7, revision)).thenReturn(13L);
        when(prices.count(7, "ACTIVE", null, true, null, null, null)).thenReturn(14L);
        var service = new AdminHomeService(mock(AdminHomeMapper.class), auth, queries, null, null, null, styles, prices,
                returns, moves, Clock.fixed(Instant.parse("2026-12-27T03:00:00Z"), ZoneOffset.UTC));
        assertThat(service.todo(7).counts()).containsEntry("TRANSFER_SHORTAGE", 11L)
                .containsEntry("STYLE_INSPECTION", 12L).containsEntry("STYLE_REVISION", 13L).containsEntry("PRICE_APPROVAL", 14L);
        verify(moves).countTransfers(transfer, List.of(-1L));
        verify(styles).count(7, inspection);
        verify(styles).count(7, revision);
        verify(prices).count(7, "ACTIVE", null, true, null, null, null);
        verifyNoMoreInteractions(moves, styles, prices);
    }
}
