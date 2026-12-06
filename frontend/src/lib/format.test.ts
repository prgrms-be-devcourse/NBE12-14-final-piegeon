import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { formatDigits, parseDigits, won } from "./format";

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
});
