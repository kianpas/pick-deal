import { readFile } from "node:fs/promises";
import { createRequire } from "node:module";
import assert from "node:assert/strict";
import { test } from "node:test";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import ts from "typescript";

const require = createRequire(import.meta.url);
async function loadTs(path, overrides = {}) {
  const source = await readFile(new URL(path, import.meta.url), "utf8");
  const { outputText } = ts.transpileModule(source, {
    compilerOptions: { module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX, esModuleInterop: true },
  });
  const compiled = { exports: {} };
  new Function("require", "module", "exports", outputText)(
    (id) => overrides[id] ?? require(id), compiled, compiled.exports,
  );
  return compiled.exports;
}
const format = await loadTs("../lib/format.ts");
const { DealCard } = await loadTs("../components/deal/DealCard.tsx", {
  "@/lib/format": format,
  "@/components/deal/DealThumbnail": { DealThumbnail: () => null },
});

function render(commentCount, status = "ACTIVE", sourceCount = 1, matchedKeywords = [], read = false, statusStale = undefined) {
  const deal = {
    id: 1, title: "테스트 상품", price: 10000, originalPrice: null, discountRate: null,
    currency: "KRW", shopName: null, thumbnailUrl: null, commentCount, status,
    sourceCount, sourceNames: ["테스트 출처"], postedAt: "2026-10-03T00:00:00Z", matchedKeywords, statusStale,
  };
  return renderToStaticMarkup(createElement(DealCard, { deal, showThumbnail: false, read }));
}

function comments(markup) {
  return markup.match(/<span class="inline-flex items-center gap-1" aria-label="댓글 \d+개">([\s\S]*?)<\/span>/)?.[1];
}

test("진행 중 상품은 댓글 20개부터 숫자만 굵게 표시한다", () => {
  for (const count of [0, 19, 20, 21]) {
    const markup = comments(render(count));
    assert.equal(markup.includes('class="font-bold"'), count >= 20);
    assert.match(markup, /class="lucide lucide-message-circle size-3"/);
    assert.doesNotMatch(markup, /text-brand|text-danger|bg-/);
  }
});

test("종료·품절 상품은 댓글이 많아도 강조하지 않는다", () => {
  for (const status of ["EXPIRED", "SOLD_OUT"]) {
    assert.doesNotMatch(comments(render(30, status)), /font-bold/);
  }
});

test("댓글 미확인은 숨기고 그룹도 전달된 대표 댓글 수만 사용한다", () => {
  assert.equal(comments(render(null)), undefined);
  assert.doesNotMatch(comments(render(19, "ACTIVE", 3)), /font-bold/);
  assert.match(comments(render(20, "ACTIVE", 3)), /font-bold/);
});

test("일치한 관심 키워드를 칩으로 표시하고 없으면 영역을 렌더하지 않는다", () => {
  const markup = render(null, "ACTIVE", 1, ["ssd", "마우스"]);
  assert.match(markup, /aria-label="일치한 관심 키워드"/);
  assert.match(markup, />#ssd</);
  assert.match(markup, />#마우스</);
  assert.doesNotMatch(render(null), /일치한 관심 키워드/);
});

test("읽은 딜은 제목을 흐리게 하고 읽음 라벨을 붙이며, 종료 표시는 그대로 우선한다", () => {
  const unread = render(null);
  const read = render(null, "ACTIVE", 1, [], true);
  assert.doesNotMatch(unread, />읽음</);
  assert.match(read, />읽음</);
  assert.match(read, /data-detail-title="true" class="[^"]*text-fg-muted/);
  assert.doesNotMatch(read, /line-through/);
  assert.match(render(null, "EXPIRED", 1, [], true), /text-fg-muted line-through/);
});

test("오래 확인하지 못한 진행 중 상품만 상태 확인 안 됨을 표시하고 종료처럼 취소선을 긋지 않는다", () => {
  const stale = render(0, "ACTIVE", 1, [], false, true);
  assert.match(stale, /상태 확인 안 됨/);
  assert.doesNotMatch(stale, /line-through/);
  assert.doesNotMatch(render(0), /상태 확인 안 됨/);
  for (const [status, label] of [["EXPIRED", "종료"], ["SOLD_OUT", "품절"]]) {
    const markup = render(0, status, 1, [], false, true);
    assert.match(markup, new RegExp(label));
    assert.doesNotMatch(markup, /상태 확인 안 됨/);
  }
});
