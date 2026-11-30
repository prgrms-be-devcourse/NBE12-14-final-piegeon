package world.chakchak.domain.memo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;
import world.chakchak.IntegrationTest;
import world.chakchak.domain.memo.entity.MemoCategory;
import world.chakchak.domain.memo.entity.MemoItem;
import world.chakchak.domain.memo.repository.MemoCategoryRepository;
import world.chakchak.domain.memo.repository.MemoItemRepository;
import world.chakchak.domain.room.entity.Room;
import world.chakchak.domain.room.entity.RoomMember;
import world.chakchak.domain.room.entity.RoomType;
import world.chakchak.domain.room.repository.RoomMemberRepository;
import world.chakchak.domain.room.repository.RoomRepository;
import world.chakchak.domain.user.entity.User;
import world.chakchak.domain.user.repository.UserRepository;

/** memo_category(V23), memo_item(V24)가 실제 MySQL에서 엔티티와 맞고, 순서값 UNIQUE가 걸리는지 확인한다. 테스트마다 되돌린다. */
@IntegrationTest
@Transactional
class MemoRepositoryTest {

    @Autowired private MemoCategoryRepository memoCategoryRepository;
    @Autowired private MemoItemRepository memoItemRepository;
    @Autowired private RoomRepository roomRepository;
    @Autowired private RoomMemberRepository roomMemberRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private Clock clock;

    @Nested
    class Create {

        @Nested
        class Success {

            @Test
            @DisplayName("메모 카테고리와 메모를 저장하면 방, 이름, 내용, 순서값, 만든 멤버가 유지된다")
            void savesCategoryAndItem() {
                RoomMember member = saveMember(saveRoom());
                MemoCategory category =
                        memoCategoryRepository.saveAndFlush(
                                MemoCategory.create(member.getRoom(), "준비물", 1000, member));
                MemoItem item =
                        memoItemRepository.saveAndFlush(
                                MemoItem.create(category, "여권", 1000, member));

                MemoCategory foundCategory =
                        memoCategoryRepository.findById(category.getId()).orElseThrow();
                MemoItem foundItem = memoItemRepository.findById(item.getId()).orElseThrow();

                assertThat(foundCategory.getRoom().getId()).isEqualTo(member.getRoom().getId());
                assertThat(foundCategory.getName()).isEqualTo("준비물");
                assertThat(foundCategory.getSortOrder()).isEqualTo(1000);
                assertThat(foundCategory.getMember().getId()).isEqualTo(member.getId());
                assertThat(foundItem.getMemoCategory().getId()).isEqualTo(category.getId());
                assertThat(foundItem.getContent()).isEqualTo("여권");
                assertThat(foundItem.getMember().getId()).isEqualTo(member.getId());
                assertThat(foundItem.getCreatedAt()).isNotNull();
            }

            @Test
            @DisplayName("다른 방이나 다른 메모 카테고리에서는 같은 순서값을 쓸 수 있다")
            void allowsSameSortOrderAcrossParents() {
                RoomMember member = saveMember(saveRoom());
                RoomMember otherMember = saveMember(saveRoom());
                MemoCategory first =
                        memoCategoryRepository.saveAndFlush(
                                MemoCategory.create(member.getRoom(), "준비물", 1000, member));
                MemoCategory second =
                        memoCategoryRepository.saveAndFlush(
                                MemoCategory.create(member.getRoom(), "준비물", 2000, member));
                memoCategoryRepository.saveAndFlush(
                        MemoCategory.create(otherMember.getRoom(), "준비물", 1000, otherMember));

                memoItemRepository.saveAndFlush(MemoItem.create(first, "여권", 1000, member));
                memoItemRepository.saveAndFlush(MemoItem.create(second, "여권", 1000, member));

                assertThat(memoCategoryRepository.countByRoom_Id(member.getRoom().getId()))
                        .isEqualTo(2);
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("같은 방에 같은 순서값의 메모 카테고리는 저장할 수 없다")
            void rejectsDuplicateCategorySortOrderInRoom() {
                RoomMember member = saveMember(saveRoom());
                memoCategoryRepository.saveAndFlush(
                        MemoCategory.create(member.getRoom(), "준비물", 1000, member));

                assertThatThrownBy(() ->
                                memoCategoryRepository.saveAndFlush(
                                        MemoCategory.create(member.getRoom(), "예산", 1000, member)))
                        .isInstanceOf(DataIntegrityViolationException.class);
            }

            @Test
            @DisplayName("같은 메모 카테고리에 같은 순서값의 메모는 저장할 수 없다")
            void rejectsDuplicateItemSortOrderInCategory() {
                RoomMember member = saveMember(saveRoom());
                MemoCategory category =
                        memoCategoryRepository.saveAndFlush(
                                MemoCategory.create(member.getRoom(), "준비물", 1000, member));
                memoItemRepository.saveAndFlush(MemoItem.create(category, "여권", 1000, member));

                assertThatThrownBy(() ->
                                memoItemRepository.saveAndFlush(
                                        MemoItem.create(category, "충전기", 1000, member)))
                        .isInstanceOf(DataIntegrityViolationException.class);
            }
        }
    }

    private Room saveRoom() {
        LocalDate start = LocalDate.now(clock).plusDays(10);
        return roomRepository.saveAndFlush(
                Room.create(
                        "자유 여행",
                        "부산",
                        start,
                        start.plusDays(1),
                        UUID.randomUUID().toString().substring(0, 8),
                        RoomType.FREE,
                        clock));
    }

    private RoomMember saveMember(Room room) {
        User user =
                userRepository.saveAndFlush(
                        User.create(UUID.randomUUID() + "@example.com", "민수", "hash"));
        return roomMemberRepository.saveAndFlush(RoomMember.create(room, user, clock));
    }
}
