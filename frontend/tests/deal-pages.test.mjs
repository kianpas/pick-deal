import { readFile } from "node:fs/promises";
import assert from "node:assert/strict";
import { test } from "node:test";
import ts from "typescript";

const source = await readFile(new URL("../lib/deal-pages.ts", import.meta.url), "utf8");
const { outputText } = ts.transpileModule(source, { compilerOptions: { module: ts.ModuleKind.ESNext } });
const { newDeals } = await import(`data:text/javascript;base64,${Buffer.from(outputText).toString("base64")}`);

const deal = (id, groupId = null) => ({ id, groupId });
const ids = (deals) => deals.map(({ id }) => id);

test("offset이 밀려 다시 온 카드는 빼고 새 카드만 순서대로 남긴다", () => {
  assert.deepEqual(ids(newDeals([deal(5), deal(4), deal(3)], [deal(3), deal(2), deal(1)])), [2, 1]);
});

test("대표 딜이 바뀐 같은 그룹도 중복으로 본다", () => {
  assert.deepEqual(ids(newDeals([deal(5, 9)], [deal(4, 9), deal(3, 8), deal(2)])), [3, 2]);
});

test("단독이던 딜이 그룹에 묶여 다시 와도 중복으로 본다", () => {
  assert.deepEqual(ids(newDeals([deal(5)], [deal(5, 9), deal(4)])), [4]);
});

test("그룹 ID와 딜 ID가 같은 숫자여도 서로 다른 카드다", () => {
  assert.deepEqual(ids(newDeals([deal(5, 7)], [deal(7)])), [7]);
});

test("받은 페이지 안의 중복도 한 번만 남기고 겹치지 않으면 그대로 둔다", () => {
  assert.deepEqual(ids(newDeals([], [deal(2), deal(2), deal(1)])), [2, 1]);
});
