package com.guild.app.common.exception;

import com.guild.app.common.logging.RequestLogContext;
import com.guild.app.shout.service.GameLanguage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void unexpectedErrorsBecome500WithTheRequestId() throws Exception {
        MDC.put(RequestLogContext.REQUEST_ID, "abc23xyz9k");
        var response = handler.handleUnexpected(new IllegalStateException("boom"), null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).containsEntry("requestId", "abc23xyz9k");
        assertThat(response.getBody().get("message")).doesNotContain("boom");
    }

    @Test
    void springMvcExceptionsKeepTheirStatus() throws Exception {
        assertThat(handler.handleUnexpected(new NoResourceFoundException(HttpMethod.GET, "x"), null).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(handler.handleUnexpected(new HttpRequestMethodNotSupportedException("PUT"), null).getStatusCode())
                .isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
    }

    @Test
    void securityExceptionsAreLeftToSpringSecurity() {
        assertThatThrownBy(() -> handler.handleUnexpected(new AccessDeniedException("no"), null))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void gameRoutesAnswerEnglishPlayersInEnglish() {
        GameLanguage language = mock(GameLanguage.class);
        when(language.text(anyString(), anyString())).thenAnswer(i -> i.getArgument(1));
        when(language.text(eq("Wes"), eq("Senha inválida"))).thenReturn("Wrong password");
        ReflectionTestUtils.setField(handler, "gameLanguage", language);
        var error = new AppException("Senha inválida", HttpStatus.BAD_REQUEST);

        var game = new MockHttpServletRequest();
        game.setParameter("character", "Wes");
        assertThat(handler.handleAppException(error, game).getBody()).containsEntry("message", "Wrong password");
        // Site (sem character): como veio; o navegador traduz pelo dicionário dele.
        assertThat(handler.handleAppException(error, new MockHttpServletRequest()).getBody()).containsEntry("message", "Senha inválida");
    }
}
