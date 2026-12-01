package com.devflow.common;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** The API serving the built frontend (DEVFLOW_STATIC_DIR), and the health check. */
@TestPropertySource(properties = "devflow.static-dir=src/test/resources/frontend-dist")
class OneServerIT extends ApiIntegrationTest {

    @Test
    void healthNeedsNoSignIn() throws Exception {
        mvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("up"))
                .andExpect(jsonPath("$.environment").value("test"));
    }

    @Test
    void servesTheAppForItsPagesWithAStrictPolicy() throws Exception {
        // MockMvc doesn't follow forwards, so "/" is checked by where it forwards to.
        mvc.perform(get("/")).andExpect(forwardedUrl("/index.html"));
        for (String page : new String[] {"/index.html", "/projects/WEB", "/qa/WEB?case=TC-342", "/releases/WEB"}) {
            mvc.perform(get(page))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("DevFlow test build")))
                    .andExpect(header().string("Cache-Control", containsString("no-cache")))
                    .andExpect(header().string("Content-Security-Policy", containsString("script-src 'self'")))
                    .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")));
        }
    }

    @Test
    void cachesHashedAssetsForAYear() throws Exception {
        mvc.perform(get("/assets/app-3f2a1b.js"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("test bundle")))
                .andExpect(header().string("Cache-Control", containsString("max-age=31536000")))
                .andExpect(header().string("Cache-Control", containsString("immutable")));
    }

    @Test
    void missingFilesAndUnknownApiPathsStayNotFound() throws Exception {
        mvc.perform(get("/assets/missing-1234.js")).andExpect(status().isNotFound());
        mvc.perform(get("/logo.png")).andExpect(status().isNotFound());
        actAs(MEMBER);
        mvc.perform(get("/api/no-such-endpoint").with(signedIn())).andExpect(status().isNotFound());
        mvc.perform(get("/../pom.xml")).andExpect(status().is4xxClientError()); // never a file outside dist
    }
}
