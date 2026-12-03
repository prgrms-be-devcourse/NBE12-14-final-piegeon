package world.chakchak.domain.survey.errorcode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import world.chakchak.global.error.ErrorCode;

@Getter
@RequiredArgsConstructor
public enum SurveyErrorCode implements ErrorCode {
    ACTIVITY_COUNT_INVALID(HttpStatus.BAD_REQUEST, "하고 싶은 것은 서로 다르게 1개부터 3개까지 골라 주세요."),
    BUDGET_INVALID(HttpStatus.BAD_REQUEST, "1인 예산은 1원부터 99,999,999원까지 넣을 수 있어요."),
    BUDGET_REQUIRED(HttpStatus.BAD_REQUEST, "1인 예산을 넣어 주세요."),
    STAY_TYPE_REQUIRED(HttpStatus.BAD_REQUEST, "숙소 종류를 골라 주세요."),
    PACE_REQUIRED(HttpStatus.BAD_REQUEST, "하루 속도를 골라 주세요.");

    private final HttpStatus status;
    private final String message;
}
