import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  confirmReadyNotice,
  confirmRuleLead,
  placeDeadlineCompactSub,
  postDeadlineConfirmTag,
  postDeadlineConfirmation,
  postDeadlineReactionHint,
  postDeadlineRuleSentence,
  wantChangeWarningBody,
} from "./place-deadline";

/** 백엔드 PlaceCandidate.canConfirm(기한 뒤 분기)과 동일한 판정식 */
function backendCanConfirm(want: number, nope: number, activeMemberCount: number): boolean {
  if (activeMemberCount <= 0) return false;
  const responded = want + nope;
  const minResponders = Math.min(2, activeMemberCount);
  return responded >= minResponders && want * 2 > responded;
}

/**
 * 완전 탐색으로 확정에 필요한 최소 (전환 인원, 미응답 추가 인원)을 구한다.
 * 이미 '별로예요'를 누른 사람이 마음을 바꾸는 부담이 더 크므로 flips를 먼저 최소화하고,
 * 같은 flips 안에서 미응답자 추가 인원(adds)을 최소화한다.
 */
function bruteForceMinEffort(
  want: number,
  nope: number,
  activeMemberCount: number,
): { flips: number; adds: number } {
  const nonVoters = activeMemberCount - want - nope;
  for (let flips = 0; flips <= nope; flips++) {
    for (let adds = 0; adds <= nonVoters; adds++) {
      if (backendCanConfirm(want + flips + adds, nope - flips, activeMemberCount)) {
        return { flips, adds };
      }
    }
  }
  throw new Error(`No solution for (${want}, ${nope}, ${activeMemberCount})`);
}

describe("postDeadlineConfirmation", () => {
  it("1~10인 방의 모든 (want, nope) 조합(285건)에서 백엔드 규칙·도달 가능성·최소 인원이 정확하다", () => {
    let checked = 0;
    for (let members = 1; members <= 10; members++) {
      for (let want = 0; want <= members; want++) {
        for (let nope = 0; nope <= members - want; nope++) {
          checked++;
          const r = postDeadlineConfirmation(want, nope, members);
          const expectedCanConfirm = backendCanConfirm(want, nope, members);
          const { flips: expectedFlips, adds: expectedAdds } = bruteForceMinEffort(want, nope, members);

          assert.equal(r.canConfirm, expectedCanConfirm, `canConfirm mismatch for N=${members}, w=${want}, n=${nope}`);
          assert.equal(r.minResponders, Math.min(2, members));
          assert.equal(r.responded, want + nope);
          assert.equal(r.nonVoters, members - want - nope);
          assert.equal(r.lacksResponders, want + nope < Math.min(2, members));
          assert.equal(r.flipsNeeded, expectedFlips, `flipsNeeded mismatch for N=${members}, w=${want}, n=${nope}`);
          assert.equal(r.addsNeeded, expectedAdds, `addsNeeded mismatch for N=${members}, w=${want}, n=${nope}`);
          assert.equal(r.needed, expectedFlips + expectedAdds);
          assert.equal(r.needsFlip, expectedFlips > 0);
          assert.ok(r.flipsNeeded >= 0 && r.flipsNeeded <= nope);
          assert.ok(r.addsNeeded >= 0 && r.addsNeeded <= r.nonVoters);
          assert.ok(r.needed <= members - want);
          assert.equal(
            backendCanConfirm(want + r.flipsNeeded + r.addsNeeded, nope - r.flipsNeeded, members),
            true,
            `post-action state must be confirmable for N=${members}, w=${want}, n=${nope}`,
          );
        }
      }
    }
    assert.equal(checked, 285);
  });

  it("멤버가 0명이면 확정 불가이며 필요 인원은 모두 0이다", () => {
    const r = postDeadlineConfirmation(0, 0, 0);
    assert.deepEqual(r, {
      minResponders: 0,
      responded: 0,
      nonVoters: 0,
      canConfirm: false,
      lacksResponders: false,
      needsFlip: false,
      needed: 0,
      flipsNeeded: 0,
      addsNeeded: 0,
    });
  });

  it("리뷰 및 QA 핵심 회귀 케이스를 정확히 계산한다", () => {
    // 2인 방 (0, 2): 둘 다 바꿔야 함 (과거 '3명 더 필요해요' 버그 케이스)
    assert.deepEqual(
      (({ needsFlip, flipsNeeded, addsNeeded, needed }) => ({ needsFlip, flipsNeeded, addsNeeded, needed }))(
        postDeadlineConfirmation(0, 2, 2),
      ),
      { needsFlip: true, flipsNeeded: 2, addsNeeded: 0, needed: 2 },
    );

    // 2인 방 (0, 1): 1명이 바꾸고 나머지 1명도 눌러야 함
    assert.deepEqual(
      (({ needsFlip, flipsNeeded, addsNeeded, needed }) => ({ needsFlip, flipsNeeded, addsNeeded, needed }))(
        postDeadlineConfirmation(0, 1, 2),
      ),
      { needsFlip: true, flipsNeeded: 1, addsNeeded: 1, needed: 2 },
    );

    // 3인 방 (0, 2, 미응답 1): 1명이 바꾸고 미응답 1명이 누르면 2:1로 확정
    assert.deepEqual(
      (({ needsFlip, flipsNeeded, addsNeeded, needed }) => ({ needsFlip, flipsNeeded, addsNeeded, needed }))(
        postDeadlineConfirmation(0, 2, 3),
      ),
      { needsFlip: true, flipsNeeded: 1, addsNeeded: 1, needed: 2 },
    );

    // 4인 방 (0, 3, 미응답 1): 1명 전환 + 미응답 1명은 2:2 동점이므로 2명 전환 필요(미응답 추가 불필요)
    assert.deepEqual(
      (({ needsFlip, flipsNeeded, addsNeeded, needed }) => ({ needsFlip, flipsNeeded, addsNeeded, needed }))(
        postDeadlineConfirmation(0, 3, 4),
      ),
      { needsFlip: true, flipsNeeded: 2, addsNeeded: 0, needed: 2 },
    );

    // 5인 방 (0, 3, 미응답 2): 1명 전환 + 미응답 2명이 누르면 3:2로 확정
    assert.deepEqual(
      (({ needsFlip, flipsNeeded, addsNeeded, needed }) => ({ needsFlip, flipsNeeded, addsNeeded, needed }))(
        postDeadlineConfirmation(0, 3, 5),
      ),
      { needsFlip: true, flipsNeeded: 1, addsNeeded: 2, needed: 3 },
    );

    // 4인 방 (1, 0, 미응답 3): 최소 응답자 2명 미달, 미응답 1명 추가만 필요
    assert.deepEqual(
      (({ lacksResponders, needsFlip, flipsNeeded, addsNeeded, needed }) => ({
        lacksResponders,
        needsFlip,
        flipsNeeded,
        addsNeeded,
        needed,
      }))(postDeadlineConfirmation(1, 0, 4)),
      { lacksResponders: true, needsFlip: false, flipsNeeded: 0, addsNeeded: 1, needed: 1 },
    );
  });

  it("응답 수가 인원을 초과하는 비정상 입력에서도 음수나 NaN 없이 확정 가능한 전환 인원을 계산한다", () => {
    const r = postDeadlineConfirmation(0, 2, 1);
    assert.equal(r.nonVoters, 0);
    assert.equal(r.needsFlip, true);
    assert.ok(Number.isInteger(r.flipsNeeded) && r.flipsNeeded >= 0 && r.flipsNeeded <= 2);
    assert.ok(Number.isInteger(r.addsNeeded) && r.addsNeeded >= 0);
    assert.equal(backendCanConfirm(0 + r.flipsNeeded + r.addsNeeded, 2 - r.flipsNeeded, 1), true);
  });
});

describe("인원별 문구 도우미", () => {
  it("1~2인 방 문구에는 '과반수' 표현이 나오지 않는다", () => {
    for (const members of [1, 2]) {
      assert.doesNotMatch(postDeadlineRuleSentence(members), /과반수/);
      assert.doesNotMatch(confirmRuleLead(members), /과반수/);
      assert.doesNotMatch(postDeadlineConfirmTag(members, "PARTIAL"), /과반수/);
      assert.doesNotMatch(postDeadlineConfirmTag(members, "FULL"), /과반수/);
      assert.doesNotMatch(placeDeadlineCompactSub(members), /과반수/);
      assert.doesNotMatch(confirmReadyNotice(true, "PARTIAL", members), /과반수/);
      assert.doesNotMatch(
        wantChangeWarningBody({
          deadlineProcessed: true,
          activeMembers: members,
          isCancel: true,
          after: postDeadlineConfirmation(members - 1, 0, members),
        }),
        /과반수/,
      );

      for (let want = 0; want <= members; want++) {
        for (let nope = 0; nope <= members - want; nope++) {
          const r = postDeadlineConfirmation(want, nope, members);
          assert.doesNotMatch(
            postDeadlineReactionHint(want, nope, members, r.canConfirm),
            /과반수/,
            `1~2인 문구에 과반수 포함: N=${members}, w=${want}, n=${nope}`,
          );
        }
      }
    }
  });

  it("3인 이상 방에서 전환과 미응답 추가가 함께 필요하면 둘 다 안내한다", () => {
    const mixed = postDeadlineReactionHint(0, 2, 3, false);
    assert.match(mixed, /1명이 '가고 싶어요'로 바꾸고 미응답 1명도 더 눌러야/);

    const flipOnly = postDeadlineReactionHint(0, 3, 4, false);
    assert.match(flipOnly, /2명이 '가고 싶어요'로 바꿔야/);
    assert.doesNotMatch(flipOnly, /더 눌러야/);
  });

  it("3인 이상 방이라도 전원 동의 상태에서는 '과반수' 대신 전원 기준 문구를 쓴다", () => {
    assert.equal(postDeadlineConfirmTag(3, "FULL"), "확정 가능");
    assert.doesNotMatch(confirmReadyNotice(true, "FULL", 3), /과반수/);
    assert.doesNotMatch(postDeadlineReactionHint(3, 0, 3, true), /과반수/);
  });
});
