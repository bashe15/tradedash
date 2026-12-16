import type { TimePoint } from "@tradedash/core";
import { AreaSeries, ColorType, createChart, CrosshairMode, type IChartApi, type ISeriesApi } from "lightweight-charts";
import { useEffect, useRef } from "react";

interface Props {
  data: TimePoint[];
  /** Line colour; the area fades from it to transparent. */
  color: string;
  height?: number;
  /** Format for the price scale and crosshair label. */
  formatValue: (v: number) => string;
  ariaLabel: string;
}

/** Single-series time chart on TradingView Lightweight Charts (crosshair + value label on hover). */
export function TimeSeriesChart({ data, color, height = 280, formatValue, ariaLabel }: Props) {
  const container = useRef<HTMLDivElement>(null);
  const chart = useRef<IChartApi | null>(null);
  const series = useRef<ISeriesApi<"Area"> | null>(null);
  const format = useRef(formatValue);
  format.current = formatValue;

  useEffect(() => {
    if (!container.current) return;
    const c = createChart(container.current, {
      autoSize: true,
      layout: {
        background: { type: ColorType.Solid, color: "transparent" },
        textColor: "#64748b",
        fontSize: 11,
        attributionLogo: false,
      },
      grid: { vertLines: { visible: false }, horzLines: { color: "#f1f5f9" } },
      rightPriceScale: { borderVisible: false },
      timeScale: { borderVisible: false },
      crosshair: { mode: CrosshairMode.Magnet },
      localization: { priceFormatter: (v: number) => format.current(v) },
      handleScroll: false,
      handleScale: false,
    });
    series.current = c.addSeries(AreaSeries, {
      lineColor: color,
      lineWidth: 2,
      topColor: `${color}33`,
      bottomColor: `${color}00`,
      priceLineVisible: false,
    });
    chart.current = c;
    return () => {
      c.remove();
      chart.current = null;
      series.current = null;
    };
  }, [color]);

  useEffect(() => {
    series.current?.setData(data);
    chart.current?.timeScale().fitContent();
  }, [data, color]);

  return <div ref={container} style={{ height }} role="img" aria-label={ariaLabel} />;
}
