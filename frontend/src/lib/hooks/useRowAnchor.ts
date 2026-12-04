"use client";

import { useLayoutEffect, useRef, useState } from "react";

const WIDE = "(min-width: 1025px)";

/**
 * 목록 줄을 누르면 상세를 오른쪽에 그 줄 높이에서 펼치기 위한 위치 (#535).
 * wide: 넓은 화면인지(좁으면 줄 아래에 펼친다). top: 목록 맨 위에서 고른 줄까지의 세로 거리(px).
 * 줄 순서 · 높이가 바뀔 수 있어(저장 뒤 '처리됨'으로 내려감, 화면 폭) 그릴 때마다 다시 잰다.
 */
export function useRowAnchor<T extends HTMLElement>(rowId: string | null) {
  const listRef = useRef<T>(null);
  const [wide, setWide] = useState(false);
  const [top, setTop] = useState(0);

  useLayoutEffect(() => {
    const mq = window.matchMedia(WIDE);
    const update = () => {
      setWide(mq.matches);
      const list = listRef.current;
      const row = rowId ? document.getElementById(rowId) : null;
      setTop(list && row ? Math.round(row.getBoundingClientRect().top - list.getBoundingClientRect().top) : 0);
    };
    update();
    mq.addEventListener("change", update);
    const ro = new ResizeObserver(update);
    if (listRef.current) ro.observe(listRef.current);
    return () => {
      mq.removeEventListener("change", update);
      ro.disconnect();
    };
  });

  return { listRef, wide, top };
}
