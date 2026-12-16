package org.haruyq.createmediasystems;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class ApiHttpTest {
    @Test
    void onlyTheApisOwnErrorBodyHasADetail() {
        assertEquals("Video unavailable", ApiHttp.detail("{\"detail\":\"Video unavailable\"}"));
        assertNull(ApiHttp.detail("<html><title>502 Bad Gateway</title></html>"));
        assertNull(ApiHttp.detail(""));
        assertEquals("HTTP 502", ApiHttp.errorDetail(502, "error code: 502"));
    }
}
