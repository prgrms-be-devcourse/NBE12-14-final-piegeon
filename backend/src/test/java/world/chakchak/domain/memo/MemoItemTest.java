package world.chakchak.domain.memo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import world.chakchak.domain.memo.entity.MemoItem;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;

class MemoItemTest {

    @Nested
    class Create {

        @Nested
        class Success {

            @Test
            @DisplayName("내용은 앞뒤 공백을 지우고 저장하며 순서값을 그대로 가진다")
            void stripsContent() {
                MemoItem item = MemoItem.create(null, "  여권 챙기기 \n", 2000, null);

                assertThat(item.getContent()).isEqualTo("여권 챙기기");
                assertThat(item.getSortOrder()).isEqualTo(2000);
            }

            @Test
            @DisplayName("내용이 500자면 만들 수 있다")
            void acceptsMaximumLengthContent() {
                MemoItem item = MemoItem.create(null, "가".repeat(500), 1000, null);

                assertThat(item.getContent()).hasSize(500);
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("내용이 비었거나 공백(전각 공백 포함)뿐이거나 500자를 넘으면 INVALID_INPUT이다")
            void rejectsInvalidContent() {
                for (String content : new String[] {null, "", "  ", "　", "가".repeat(501)}) {
                    assertThatThrownBy(() -> MemoItem.create(null, content, 1000, null))
                            .isInstanceOfSatisfying(
                                    BusinessException.class,
                                    e ->
                                            assertThat(e.getErrorCode())
                                                    .isEqualTo(CommonErrorCode.INVALID_INPUT));
                }
            }
        }
    }

    @Nested
    class Update {

        @Nested
        class Success {

            @Test
            @DisplayName("내용을 바꾸면 앞뒤 공백을 지운 새 내용이 된다")
            void changesContent() {
                MemoItem item = MemoItem.create(null, "여권", 1000, null);

                item.changeContent(" 여권과 충전기 ");

                assertThat(item.getContent()).isEqualTo("여권과 충전기");
            }

            @Test
            @DisplayName("새 메모의 버전은 0이고, 내용이 실제로 바뀔 때만 버전이 1 오른다")
            void increasesVersionOnlyWhenChanged() {
                MemoItem item = MemoItem.create(null, "여권", 1000, null);
                assertThat(item.getVersion()).isZero();

                assertThat(item.changeContent("여권 ")).isFalse();
                assertThat(item.getVersion()).isZero();

                assertThat(item.changeContent("여권과 충전기")).isTrue();
                assertThat(item.getVersion()).isEqualTo(1);
                assertThat(item.isSameVersion(1)).isTrue();
                assertThat(item.isSameVersion(0)).isFalse();
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("빈 내용이나 500자를 넘는 내용으로 바꾸면 INVALID_INPUT이고 내용은 그대로다")
            void rejectsInvalidChange() {
                MemoItem item = MemoItem.create(null, "여권", 1000, null);

                assertThatThrownBy(() -> item.changeContent(""))
                        .isInstanceOf(BusinessException.class);
                assertThatThrownBy(() -> item.changeContent("가".repeat(501)))
                        .isInstanceOf(BusinessException.class);
                assertThat(item.getContent()).isEqualTo("여권");
                assertThat(item.getVersion()).isZero();
            }
        }
    }
}
