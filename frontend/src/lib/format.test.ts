import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { budgetHint, formatDigits, koreanWon, parseDigits, roundBudgetToMan, won } from "./format";

describe("금액 표기 및 숫자 입력 도우미", () => {
  it("won은 만원 변환 없이 천 단위 쉼표를 붙여 원 단위로 표기한다", () => {
    assert.equal(won(1), "1원");
    assert.equal(won(1_400_000), "1,400,000원");
    assert.equal(won(99_999_999), "99,999,999원");
    assert.equal(won(100_000_000), "100,000,000원");
  });

  it("parseDigits는 숫자 외 문자를 제거하고 불필요한 앞자리 0을 뗀다", () => {
    assert.equal(parseDigits("1,400,000원"), "1400000");
    assert.equal(parseDigits("000150000"), "150000");
    assert.equal(parseDigits("000"), "0");
    assert.equal(parseDigits("abc"), "");
  });

  it("formatDigits는 숫자 문자열에 천 단위 쉼표를 붙인다", () => {
    assert.equal(formatDigits(""), "");
    assert.equal(formatDigits("999"), "999");
    assert.equal(formatDigits("1400000"), "1,400,000");
    assert.equal(formatDigits("100000000"), "100,000,000");
  });

  it("koreanWon은 억·만·원 단위로 읽기 쉽게 변환한다", () => {
    assert.equal(koreanWon(0), "0원");
    assert.equal(koreanWon(5_000), "5,000원");
    assert.equal(koreanWon(10_000), "1만원");
    assert.equal(koreanWon(1_400_000), "140만원");
    assert.equal(koreanWon(1_234_567), "123만 4,567원");
    assert.equal(koreanWon(99_999_999), "9,999만 9,999원");
    assert.equal(koreanWon(100_000_000), "1억원");
    assert.equal(koreanWon(120_000_000), "1억 2,000만원");
  });

  it("roundBudgetToMan은 백엔드 AgendaOption.roundBudget과 동일하게 1만원~9,999만원으로 반올림한다", () => {
    assert.equal(roundBudgetToMan(1), 10_000);
    assert.equal(roundBudgetToMan(14_999), 10_000);
    assert.equal(roundBudgetToMan(15_000), 20_000);
    assert.equal(roundBudgetToMan(1_226_000), 1_230_000);
    assert.equal(roundBudgetToMan(1_234_567), 1_230_000);
    assert.equal(roundBudgetToMan(99_995_000), 99_990_000);
    assert.equal(roundBudgetToMan(99_999_999), 99_990_000);
  });

  it("budgetHint는 단위 미리보기, 만원 반올림 결과, 상한 초과 안내를 보여 준다", () => {
    assert.equal(
      budgetHint("", 99_999_999, "survey"),
      "최대 99,999,999원까지 입력할 수 있어요. 투표 선지는 만원 단위로 반올림해 만들어져요",
    );
    assert.equal(
      budgetHint("1400000", 99_999_999, "survey"),
      "140만원 · 투표 선지는 만원 단위로 반올림해 만들어져요",
    );
    assert.equal(
      budgetHint("1234567", 99_999_999, "survey"),
      "123만 4,567원 · 투표 선지는 123만원으로 만들어져요",
    );
    assert.equal(
      budgetHint("1400000", 99_999_999, "option"),
      "140만원 선지로 추가돼요",
    );
    assert.equal(
      budgetHint("1226000", 99_999_999, "option"),
      "122만 6,000원 · 123만원 선지로 반올림해 추가돼요",
    );
    assert.equal(
      budgetHint("120000000", 99_999_999, "survey"),
      "1억 2,000만원 · 최대 99,999,999원까지 입력할 수 있어요",
    );
  });
});
