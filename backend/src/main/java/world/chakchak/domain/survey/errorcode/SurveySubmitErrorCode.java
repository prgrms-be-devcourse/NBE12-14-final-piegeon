package world.chakchak.domain.survey.errorcode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import world.chakchak.global.error.ErrorCode;

@Getter
@RequiredArgsConstructor
public enum SurveySubmitErrorCode implements ErrorCode {
    INVALID_ACTIVITY_COUNT(HttpStatus.BAD_REQUEST, "하고 싶은 것은 서로 다르게 1개부터 3개까지 골라 주세요."),
    ALREADY_SUBMITTED(HttpStatus.CONFLICT, "이미 설문을 냈어요.");

    private final HttpStatus status;
    private final String message;
}
