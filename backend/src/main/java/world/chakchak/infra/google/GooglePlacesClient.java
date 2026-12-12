package world.chakchak.infra.google;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import world.chakchak.domain.place.dto.GooglePlace;
import world.chakchak.domain.place.dto.PlaceSearchResult;
import world.chakchak.domain.place.errorcode.PlaceErrorCode;
import world.chakchak.domain.place.service.PlaceSearchClient;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;

@Slf4j
@Component
@RequiredArgsConstructor
public class GooglePlacesClient implements PlaceSearchClient {

    static final String SEARCH_TEXT_PATH = "/v1/places:searchText";
    static final String API_KEY_HEADER = "X-Goog-Api-Key";
    static final String FIELD_MASK_HEADER = "X-Goog-FieldMask";
    static final String LANGUAGE_CODE = "ko";

    // Pro SKU 무료 범위 내에서 필요한 필드만 요청해 사진 API 과금을 피한다.
    static final String SEARCH_FIELD_MASK =
            "places.id,places.displayName,places.formattedAddress,places.primaryType,"
                    + "places.primaryTypeDisplayName,places.googleMapsUri,nextPageToken";

    static final String PLACE_DETAILS_PATH = "/v1/places/{placeId}";

    static final String DETAILS_FIELD_MASK =
            "id,displayName,formattedAddress,primaryType,primaryTypeDisplayName,googleMapsUri";

    private final RestClient googlePlacesRestClient;
    private final GooglePlacesProperties properties;
    private final GooglePlacesQuotaGuard quotaGuard;

    @Override
    public PlaceSearchResult search(String query, String pageToken) {
        quotaGuard.acquire();
        SearchTextResponse response;
        try {
            response =
                    googlePlacesRestClient
                            .post()
                            .uri(SEARCH_TEXT_PATH)
                            .header(API_KEY_HEADER, properties.apiKey())
                            .header(FIELD_MASK_HEADER, SEARCH_FIELD_MASK)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(new SearchTextRequest(query, pageToken, LANGUAGE_CODE))
                            .retrieve()
                            .body(SearchTextResponse.class);
        } catch (RestClientResponseException e) {
            HttpStatusCode status = e.getStatusCode();
            String body = e.getResponseBodyAsString();
            if (status.isSameCodeAs(HttpStatus.BAD_REQUEST) && pageToken != null) {
                log.info("Google Places pageToken 거절: body={}", body);
                throw new BusinessException(CommonErrorCode.INVALID_INPUT);
            }
            throw toPlacesApiError(e);
        } catch (RestClientException e) {
            log.warn("Google Places 호출 실패: {}", e.getMessage());
            throw new BusinessException(PlaceErrorCode.PLACES_API_ERROR);
        }

        if (response == null || response.places() == null) {
            return new PlaceSearchResult(List.of(), null);
        }
        List<GooglePlace> places =
                response.places().stream().map(PlaceItem::toGooglePlace).toList();
        return new PlaceSearchResult(places, response.nextPageToken());
    }

    @Override
    public Optional<GooglePlace> findById(String googlePlaceId) {
        quotaGuard.acquire();
        PlaceItem item;
        try {
            item =
                    googlePlacesRestClient
                            .get()
                            .uri(
                                    PLACE_DETAILS_PATH + "?languageCode={languageCode}",
                                    googlePlaceId,
                                    LANGUAGE_CODE)
                            .header(API_KEY_HEADER, properties.apiKey())
                            .header(FIELD_MASK_HEADER, DETAILS_FIELD_MASK)
                            .retrieve()
                            .body(PlaceItem.class);
        } catch (RestClientResponseException e) {
            // 404(없는 장소)와 400(잘못된 장소 ID) 모두 조회 불가로 처리한다.
            HttpStatusCode status = e.getStatusCode();
            if (status.isSameCodeAs(HttpStatus.NOT_FOUND)
                    || status.isSameCodeAs(HttpStatus.BAD_REQUEST)) {
                log.info(
                        "Google Places 장소 없음: id={} status={} body={}",
                        googlePlaceId,
                        status.value(),
                        e.getResponseBodyAsString());
                return Optional.empty();
            }
            throw toPlacesApiError(e);
        } catch (RestClientException e) {
            log.warn("Google Places 호출 실패: {}", e.getMessage());
            throw new BusinessException(PlaceErrorCode.PLACES_API_ERROR);
        }
        GooglePlace place = item == null ? null : item.toGooglePlace();
        if (place == null || place.name() == null || place.name().isBlank()) {
            // place_candidate.name이 NOT NULL이라 이름 없는 장소는 등록 불가로 취급한다.
            log.info("Google Places 이름 없는 장소 : id={}", googlePlaceId);
            return Optional.empty();
        }
        return Optional.of(place);
    }

    private BusinessException toPlacesApiError(RestClientResponseException e) {
        HttpStatusCode status = e.getStatusCode();
        if (status.is4xxClientError() && !status.isSameCodeAs(HttpStatus.TOO_MANY_REQUESTS)) {
            log.error(
                    "Google Places 요청 오류: status={} body={}",
                    status.value(),
                    e.getResponseBodyAsString());
        } else {
            log.warn("Google Places 일시 오류: status={}", status.value());
        }
        return new BusinessException(PlaceErrorCode.PLACES_API_ERROR);
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record SearchTextRequest(String textQuery, String pageToken, String languageCode) {}

    private record SearchTextResponse(List<PlaceItem> places, String nextPageToken) {}

    private record PlaceItem(
            String id,
            DisplayName displayName,
            String formattedAddress,
            String primaryType,
            DisplayName primaryTypeDisplayName,
            String googleMapsUri) {
        GooglePlace toGooglePlace() {
            String name = displayName == null ? null : displayName.text();
            String typeLabel =
                    primaryTypeDisplayName == null ? null : primaryTypeDisplayName.text();
            return new GooglePlace(
                    id, name, formattedAddress, primaryType, typeLabel, googleMapsUri);
        }
    }

    private record DisplayName(String text) {}
}
