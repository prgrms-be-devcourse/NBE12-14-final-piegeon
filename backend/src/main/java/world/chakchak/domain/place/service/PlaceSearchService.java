package world.chakchak.domain.place.service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import world.chakchak.domain.place.dto.GooglePlace;
import world.chakchak.domain.place.dto.PlaceSearchResponse;
import world.chakchak.domain.place.dto.PlaceSearchResponse.PlaceSearchItem;
import world.chakchak.domain.place.dto.PlaceSearchResult;
import world.chakchak.domain.place.entity.PlaceCandidate;
import world.chakchak.domain.place.repository.PlaceCandidateRepository;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomStatus;
import world.chakchak.domain.room.service.RoomMemberService;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;

/**
 * Google 호출 대기 중 DB 커넥션을 점유하지 않기 위해 @Transactional을 붙이지 않는다.
 *
 * <p>비잠금 읽기 조회라 alreadyRegistered가 일시적으로 어긋나도 등록 시 409로 막는다.
 */
@Service
@RequiredArgsConstructor
public class PlaceSearchService {

    private final RoomMemberService roomMemberService;
    private final PlaceSearchClient placeSearchClient;
    private final PlaceCandidateRepository placeCandidateRepository;

    public PlaceSearchResponse search(Long roomId, Long userId, String query, String pageToken) {
        // 멤버 조회 쿼리가 방을 함께 fetch하므로 트랜잭션 밖에서도 방 상태를 읽을 수 있다.
        Room room = roomMemberService.getActiveMember(roomId, userId).getRoom();
        if (room.getStatus() != RoomStatus.PLANNING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATUS);
        }

        // 여행지를 앞에 붙이지 않으면 전국 검색 결과가 섞인다.
        PlaceSearchResult result =
                placeSearchClient.search(room.getDestination() + " " + query, pageToken);

        List<String> googlePlaceIds =
                result.places().stream().map(GooglePlace::googlePlaceId).toList();
        Set<String> registered =
                placeCandidateRepository
                        .findAllByRoom_IdAndGooglePlaceIdIn(roomId, googlePlaceIds)
                        .stream()
                        .map(PlaceCandidate::getGooglePlaceId)
                        .collect(Collectors.toSet());

        List<PlaceSearchItem> places =
                result.places().stream()
                        .map(place ->
                                new PlaceSearchItem(
                                        place.googlePlaceId(),
                                        place.name(),
                                        place.address(),
                                        place.placeType(),
                                        place.placeTypeLabel(),
                                        place.googleMapsUrl(),
                                        registered.contains(place.googlePlaceId())))
                        .toList();
        return new PlaceSearchResponse(places, result.nextPageToken());
    }
}
