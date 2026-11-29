// Copyright 2026 LinkedNodeDigital
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.openvie.api.auth.controller;

import com.jayway.jsonpath.JsonPath;
import com.openvie.api.testsupport.PostgresTestContainer;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CSRF contract for the cookie-authenticated auth endpoints: browsers receive
 * a readable token, refresh/logout without it are rejected, and Bearer traffic
 * stays stateless and exempt.
 */
@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.jpa.show-sql=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CsrfProtectionTest {

    private static final String JDBC_URL =
            PostgresTestContainer.createDatabase("openvie_csrf");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> JDBC_URL);
        registry.add("spring.datasource.username", PostgresTestContainer::username);
        registry.add("spring.datasource.password", PostgresTestContainer::password);
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void csrfEndpointIssuesReadableTokenCookie() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn();

        Cookie tokenCookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(tokenCookie);
        assertEquals(tokenCookie.getValue(), JsonPath.read(result.getResponse().getContentAsString(), "$.token"));
    }

    @Test
    void refreshWithoutCsrfTokenIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh"))
                .andExpect(status().isForbidden());
    }

    @Test
    void csrfTokenAndCookieReachTheRefreshService() throws Exception {
        MvcResult issued = mockMvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie tokenCookie = issued.getResponse().getCookie("XSRF-TOKEN");
        String token = JsonPath.read(issued.getResponse().getContentAsString(), "$.token");

        MvcResult result = mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(tokenCookie)
                        .header("X-XSRF-TOKEN", token))
                .andReturn();

        assertNotEquals(403, result.getResponse().getStatus());
    }

    @Test
    void bearerRefreshIsCsrfExempt() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("Authorization", "Bearer ovk_test"))
                .andReturn();

        assertNotEquals(403, result.getResponse().getStatus());
    }
}
