package world.chakchak.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

@ExtendWith(MockitoExtension.class)
class SecurityHandlerTest {

    @Mock private HandlerExceptionResolver handlerExceptionResolver;
    @Mock private SecurityContextRepository securityContextRepository;

    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Nested
    class AccessDenied {

        private final AccessDeniedException exception = new AccessDeniedException("거부");

        @Nested
        class Success {

            @Test
            @DisplayName("예외 처리기가 응답을 만들면 그 응답을 그대로 쓴다")
            void resolved() throws Exception {
                given(handlerExceptionResolver.resolveException(request, response, null, exception))
                        .willReturn(new ModelAndView());

                new ApiAccessDeniedHandler(handlerExceptionResolver)
                        .handle(request, response, exception);

                assertThat(response.getStatus()).isEqualTo(200);
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("예외 처리기가 처리하지 못하면 403을 보낸다")
            void notResolved() throws Exception {
                given(handlerExceptionResolver.resolveException(request, response, null, exception))
                        .willReturn(null);

                new ApiAccessDeniedHandler(handlerExceptionResolver)
                        .handle(request, response, exception);

                assertThat(response.getStatus()).isEqualTo(403);
            }
        }
    }

    @Nested
    class Login {

        private final LoginUser loginUser = new LoginUser(1L, "a@chakchak.test");

        @Nested
        class Success {

            @Test
            @DisplayName("로그인 전 세션이 있으면 세션 ID를 새로 발급한다")
            void changesExistingSessionId() {
                String before = request.getSession(true).getId();

                new SessionAuthenticator(securityContextRepository)
                        .login(loginUser, request, response);

                assertThat(request.getSession(false).getId()).isNotEqualTo(before);
                verify(securityContextRepository).saveContext(any(), any(), any());
            }

            @Test
            @DisplayName("세션이 없으면 세션 ID를 바꾸지 않고 인증 정보만 저장한다")
            void withoutSession() {
                new SessionAuthenticator(securityContextRepository)
                        .login(loginUser, request, response);

                assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal())
                        .isEqualTo(loginUser);
                verify(securityContextRepository).saveContext(any(), any(), any());
            }
        }
    }
}
