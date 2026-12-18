package com.logiflow.exception;

import com.logiflow.config.TimeConfig;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = GlobalExceptionHandlerTest.DummyValidationController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({
    GlobalExceptionHandlerTest.DummyValidationController.class,
    GlobalExceptionHandler.class,
    TimeConfig.class
})
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @RestController
    @RequestMapping("/test-errors")
    static class DummyValidationController {

        record SampleRequest(@NotBlank(message = "shipmentId is required") String shipmentId) {
        }

        @PostMapping("/validate")
        String validate(@Valid @RequestBody SampleRequest request) {
            return request.shipmentId();
        }

        @GetMapping("/not-found")
        void notFound() {
            throw new ResourceNotFoundException("Partner not found.");
        }

        @GetMapping("/duplicate")
        void duplicate() {
            throw new DuplicateResourceException("Duplicate shipmentId for partner.");
        }

        @GetMapping("/unexpected")
        void unexpected() {
            throw new IllegalStateException("Sensitive SQL detail: password=secret");
        }
    }

    @Test
    void returnsBadRequestWithFieldErrorsWhenDtoValidationFails() throws Exception {
        mockMvc.perform(
                post("/test-errors/validate")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"shipmentId\":\"\"}")
            )
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.message").value("Request validation failed."))
            .andExpect(jsonPath("$.fieldErrors[0].field").value("shipmentId"))
            .andExpect(jsonPath("$.fieldErrors[0].message").value("shipmentId is required"));
    }

    @Test
    void returnsNotFoundForResourceNotFoundException() throws Exception {
        mockMvc.perform(get("/test-errors/not-found"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.message").value("Partner not found."));
    }

    @Test
    void returnsConflictForDuplicateResourceException() throws Exception {
        mockMvc.perform(get("/test-errors/duplicate"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.message").value("Duplicate shipmentId for partner."));
    }

    @Test
    void masksInternalExceptionDetailsOnUnexpectedFailure() throws Exception {
        mockMvc.perform(get("/test-errors/unexpected"))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.status").value(500))
            .andExpect(jsonPath("$.message").value("An unexpected internal error occurred."))
            .andExpect(content().string(not(containsString("Sensitive SQL detail"))))
            .andExpect(content().string(not(containsString("password=secret"))));
    }
}
