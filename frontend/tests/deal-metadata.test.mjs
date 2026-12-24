import { readFile } from "node:fs/promises";
import assert from "node:assert/strict";
import { test } from "node:test";
import ts from "typescript";

async function load(file, requireModule = (id) => { throw new Error(`unexpected import: ${id}`); }) {
  const source = await readFile(new URL(`../lib/${file}.ts`, import.meta.url), "utf8");
  const { outputText } = ts.transpileModule(source, {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 },
  });
  const compiled = { exports: {} };
  new Function("require", "module", "exports", outputText)(requireModule, compiled, compiled.exports);
  return compiled.exports;
}

const format = await load("format");
const { dealMetadata } = await load("deal-metadata", (id) => {
  if (id === "@/lib/format") return format;
  throw new Error(`unexpected import: ${id}`);
});
const deal = { title: "SSD 1TB", price: 89000, currency: "KRW", shopName: "지마켓", sourceName: "개드립", status: "ACTIVE" };

test("상품명을 탭 제목과 공유 제목에 함께 쓴다", () => {
  const metadata = dealMetadata(deal);
  assert.equal(metadata.title, "SSD 1TB | PickDeal");
  assert.equal(metadata.description, "89,000원 · 지마켓 · 개드립 게시글");
  assert.equal(metadata.openGraph.title, metadata.title);
  assert.equal(metadata.openGraph.description, metadata.description);
});

test("종료·품절을 제목에 표시한다", () => {
  assert.equal(dealMetadata({ ...deal, status: "EXPIRED" }).title, "[종료] SSD 1TB | PickDeal");
  assert.equal(dealMetadata({ ...deal, status: "SOLD_OUT" }).title, "[품절] SSD 1TB | PickDeal");
});

test("미확인 가격은 생략하고 0원은 무료로, 판매처는 제목 말머리로 보완한다", () => {
  assert.equal(dealMetadata({ ...deal, price: null }).description, "지마켓 · 개드립 게시글");
  const free = dealMetadata({ ...deal, title: "[스팀] 게임", price: 0, shopName: null });
  assert.equal(free.title, "게임 | PickDeal");
  assert.equal(free.description, "무료 · 스팀 · 개드립 게시글");
});
