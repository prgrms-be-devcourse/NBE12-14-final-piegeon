package world.chakchak.domain.changelog.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import world.chakchak.domain.changelog.entity.ChangeLog;
import world.chakchak.domain.changelog.entity.EventKind;

public interface ChangeLogRepository extends Repository<ChangeLog, Long> {

    <S extends ChangeLog> S save(S changeLog);

    Optional<ChangeLog> findById(Long id);

    Optional<ChangeLog> findTopByRoom_IdOrderByIdDesc(Long roomId);

    Slice<ChangeLog> findAllByRoom_IdOrderByIdDesc(Long roomId, Pageable pageable);

    Slice<ChangeLog> findAllByRoom_IdAndIdLessThanOrderByIdDesc(
            Long roomId, Long cursor, Pageable pageable);

    @EntityGraph(attributePaths = {"room", "actor.user"})
    @Query(
            """
            select changeLog
            from ChangeLog changeLog
            where changeLog.room.id = :roomId
                and (:cursor is null or changeLog.id < :cursor)
            order by changeLog.id desc
            """)
    Slice<ChangeLog> findTimelinePage(
            @Param("roomId") Long roomId, @Param("cursor") Long cursor, Pageable pageable);

    @EntityGraph(attributePaths = {"actor.user"})
    List<ChangeLog> findTop201ByRoom_IdAndIdGreaterThanOrderByIdAsc(Long roomId, Long lastEventId);

    @Query(
            """
            select changeLog
            from ChangeLog changeLog
            where changeLog.room.id = :roomId
                and changeLog.createdAt > :since
                and (changeLog.actor is null or changeLog.actor.id <> :memberId)
            order by changeLog.id asc
            """)
    List<ChangeLog> findAfterSeenExcludingActor(
            @Param("roomId") Long roomId,
            @Param("memberId") Long memberId,
            @Param("since") LocalDateTime since);

    @Query(
            """
            select changeLog
            from ChangeLog changeLog
            where changeLog.room.id = :roomId
                and changeLog.createdAt > :since
                and (changeLog.actor is null or changeLog.actor.id <> :memberId)
                and changeLog.eventKind = :eventKind
            order by changeLog.id asc
            """)
    List<ChangeLog> findPlaceRegistrationsAfterSeenExcludingActor(
            @Param("roomId") Long roomId,
            @Param("memberId") Long memberId,
            @Param("since") LocalDateTime since,
            @Param("eventKind") EventKind eventKind);

    @Query(
            value =
                    """
                    with filtered as (
                        select
                            id,
                            event_kind,
                            created_at,
                            count(*) over summary_order as change_count,
                            first_value(id) over summary_order as first_id,
                            row_number() over summary_order as line_order
                        from change_log
                        where plan_room_id = :roomId
                            and created_at > :since
                            and (plan_room_member_id is null or plan_room_member_id <> :memberId)
                            and event_kind <> 'PLACE_REGISTERED'
                        window summary_order as (
                            partition by event_kind
                            order by id
                            rows between unbounded preceding and unbounded following
                        )
                    ),
                    regular_lines as (
                        select
                            filtered.event_kind as groupKind,
                            filtered.change_count as changeCount,
                            filtered.first_id as firstId,
                            change_log.summary as line,
                            filtered.line_order as lineOrder
                        from filtered
                        join change_log on change_log.id = filtered.id
                        where filtered.event_kind <> 'SCHEDULE_CHANGED'
                            and filtered.line_order <= 5
                    ),
                    schedule_day_counts as (
                        select
                            date(created_at) as schedule_date,
                            count(*) as change_count,
                            max(change_count) as total_count,
                            max(first_id) as first_id,
                            min(id) as first_day_id
                        from filtered
                        where event_kind = 'SCHEDULE_CHANGED'
                        group by date(created_at)
                    ),
                    schedule_ranked as (
                        select
                            schedule_date,
                            change_count,
                            total_count,
                            first_id,
                            first_day_id,
                            row_number() over (order by first_day_id) as line_order
                        from schedule_day_counts
                    )
                    select summary_lines.groupKind,
                           summary_lines.changeCount,
                           summary_lines.firstId,
                           summary_lines.line,
                           summary_lines.lineOrder
                    from (
                        select groupKind, changeCount, firstId, line, lineOrder
                        from regular_lines

                        union all

                        select 'SCHEDULE_CHANGED' as groupKind,
                               schedule_ranked.total_count as changeCount,
                               schedule_ranked.first_id as firstId,
                               concat(
                                   date_format(schedule_ranked.schedule_date, '%Y-%m-%d'),
                                   ' 일정 ', schedule_ranked.change_count, '건 변경'
                               ) as line,
                               schedule_ranked.line_order as lineOrder
                        from schedule_ranked
                        where schedule_ranked.line_order <= 5
                    ) summary_lines
                    order by summary_lines.firstId, summary_lines.lineOrder
                    """,
            nativeQuery = true)
    List<SummaryLineProjection> findSummaryLinesAfterSeenExcludingActor(
            @Param("roomId") Long roomId,
            @Param("memberId") Long memberId,
            @Param("since") LocalDateTime since);

    interface SummaryLineProjection {
        String getGroupKind();

        Long getChangeCount();

        Long getFirstId();

        String getLine();

        Integer getLineOrder();
    }
}
