package world.chakchak.domain.memo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import world.chakchak.domain.memo.entity.MemoCategory;
import world.chakchak.global.error.BusinessException;
import world.chakchak.global.error.CommonErrorCode;

class MemoCategoryTest {

    @Nested
    class Create {

        @Nested
        class Success {

            @Test
            @DisplayName("이름은 앞뒤 공백을 지우고 저장하며 순서값을 그대로 가진다")
            void stripsName() {
                MemoCategory category = MemoCategory.create(null, "  준비물  ", 1000, null);

                assertThat(category.getName()).isEqualTo("준비물");
                assertThat(category.getSortOrder()).isEqualTo(1000);
            }

            @Test
            @DisplayName("이름이 30자면 만들 수 있다")
            void acceptsMaximumLengthName() {
                MemoCategory category = MemoCategory.create(null, "가".repeat(30), 1000, null);

                assertThat(category.getName()).hasSize(30);
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("이름이 비었거나 공백(전각 공백 포함)뿐이거나 30자를 넘으면 INVALID_INPUT이다")
            void rejectsInvalidName() {
                for (String name : new String[] {null, "", "   ", "　　", "가".repeat(31)}) {
                    assertThatThrownBy(() -> MemoCategory.create(null, name, 1000, null))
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
            @DisplayName("이름을 바꾸면 앞뒤 공백을 지운 새 이름이 된다")
            void renames() {
                MemoCategory category = MemoCategory.create(null, "준비물", 1000, null);

                category.rename(" 예산 ");

                assertThat(category.getName()).isEqualTo("예산");
            }
        }

        @Nested
        class Failure {

            @Test
            @DisplayName("빈 이름이나 30자를 넘는 이름으로 바꾸면 INVALID_INPUT이고 이름은 그대로다")
            void rejectsInvalidRename() {
                MemoCategory category = MemoCategory.create(null, "준비물", 1000, null);

                assertThatThrownBy(() -> category.rename("  "))
                        .isInstanceOf(BusinessException.class);
                assertThatThrownBy(() -> category.rename("가".repeat(31)))
                        .isInstanceOf(BusinessException.class);
                assertThat(category.getName()).isEqualTo("준비물");
            }
        }
    }
}
