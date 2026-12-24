"use client";

import Link from "next/link";
import { useEffect, useTransition } from "react";
import { AppShell } from "@/components/layout/AppShell";

/** 백엔드 장애 등 예상하지 못한 오류 화면. retry는 서버 데이터를 다시 받아 렌더한다. */
export default function ErrorPage({ error, retry }: { error: unknown; retry: () => void }) {
  const [pending, startTransition] = useTransition();

  useEffect(() => {
    console.error(error);
  }, [error]);

  return (
    <AppShell>
      <div className="mx-auto w-full max-w-3xl space-y-4 rounded-xl border border-dashed border-border px-4 py-12 text-center">
        <h1 className="text-base font-semibold text-fg">페이지를 불러오지 못했어요.</h1>
        <p role="status" className="text-sm text-fg-muted">
          {pending ? "다시 불러오는 중입니다." : "일시적인 문제일 수 있어요. 잠시 후 다시 시도해 주세요."}
        </p>
        <div className="flex flex-wrap items-center justify-center gap-2">
          <button
            type="button"
            disabled={pending}
            onClick={() => startTransition(() => retry())}
            className="inline-flex min-h-11 items-center rounded-lg border border-border bg-surface px-4 py-2 text-sm font-medium text-fg-muted transition hover:bg-surface-hover hover:text-fg disabled:opacity-60"
          >
            다시 시도
          </button>
          <Link href="/" className="inline-flex min-h-11 items-center rounded-lg px-3 py-2 text-sm text-brand">
            핫딜 목록으로
          </Link>
        </div>
      </div>
    </AppShell>
  );
}
