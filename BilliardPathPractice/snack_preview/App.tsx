import React, { useMemo, useRef, useState } from 'react';
import {
  PanResponder,
  SafeAreaView,
  ScrollView,
  StyleSheet,
  Text,
  TouchableOpacity,
  View,
  useWindowDimensions,
} from 'react-native';
import Svg, { Circle, G, Line, Rect, Text as SvgText } from 'react-native-svg';

type Point2D = { x: number; y: number };
type CushionWall = 'LEFT' | 'RIGHT' | 'TOP' | 'BOTTOM' | 'CORNER';
type TableBounds = { left: number; top: number; right: number; bottom: number };

type BounceSegment = {
  segmentIndex: number;
  start: Point2D;
  end: Point2D;
  hitWall: CushionWall;
  incidenceAngleDeg: number;
};

type MirrorAimGuide = {
  wall: CushionWall;
  bouncePoint: Point2D;
  mirroredOrigin: Point2D;
  unfoldedTargetEnd: Point2D;
};

type BankPathResult = {
  segments: BounceSegment[];
  mirrorGuide: MirrorAimGuide | null;
  effectiveBounds: TableBounds;
};

const EPS = 1e-4;
const CORNER_EPS = 1e-2;

const BOUNCE_COLORS = [
  '#38BDF8',
  '#22D3EE',
  '#34D399',
  '#A3E635',
  '#FACC15',
  '#FB923C',
  '#F87171',
  '#F472B6',
  '#C084FC',
  '#818CF8',
  '#E2E8F0',
];

function insetBounds(bounds: TableBounds, radius: number): TableBounds {
  const w = bounds.right - bounds.left;
  const h = bounds.bottom - bounds.top;
  const safeR = Math.max(0, radius);
  const clamped = Math.min(safeR, Math.max(0, w * 0.45), Math.max(0, h * 0.45));
  return {
    left: bounds.left + clamped,
    top: bounds.top + clamped,
    right: bounds.right - clamped,
    bottom: bounds.bottom - clamped,
  };
}

function calculateMirrorSymmetryPoint(
  point: Point2D,
  bounds: TableBounds,
  wall: CushionWall
): Point2D {
  switch (wall) {
    case 'LEFT':
      return { x: 2 * bounds.left - point.x, y: point.y };
    case 'RIGHT':
      return { x: 2 * bounds.right - point.x, y: point.y };
    case 'TOP':
      return { x: point.x, y: 2 * bounds.top - point.y };
    case 'BOTTOM':
      return { x: point.x, y: 2 * bounds.bottom - point.y };
    case 'CORNER':
      return point;
  }
}

function calculateBouncePath(
  cue: Point2D,
  target: Point2D,
  table: TableBounds,
  maxBounces: number,
  ballRadius: number,
  startFromTarget: boolean
): BankPathResult {
  const effective = insetBounds(table, ballRadius);
  const ew = effective.right - effective.left;
  const eh = effective.bottom - effective.top;
  if (ew <= 2 || eh <= 2) {
    return { segments: [], mirrorGuide: null, effectiveBounds: effective };
  }

  const rawDx = target.x - cue.x;
  const rawDy = target.y - cue.y;
  const len = Math.hypot(rawDx, rawDy);
  if (len < EPS) {
    return { segments: [], mirrorGuide: null, effectiveBounds: effective };
  }

  let dx = rawDx / len;
  let dy = rawDy / len;

  const origin = startFromTarget ? target : cue;
  const margin = Math.min(0.5, Math.min(ew, eh) * 0.1);
  let current: Point2D = {
    x: Math.min(effective.right - margin, Math.max(effective.left + margin, origin.x)),
    y: Math.min(effective.bottom - margin, Math.max(effective.top + margin, origin.y)),
  };

  const bounceLimit = Math.min(10, Math.max(1, Math.round(maxBounces)));
  const totalSegments = bounceLimit + 1;
  const segments: BounceSegment[] = [];

  for (let index = 0; index < totalSegments; index++) {
    const tx =
      dx > EPS
        ? (effective.right - current.x) / dx
        : dx < -EPS
        ? (effective.left - current.x) / dx
        : Number.POSITIVE_INFINITY;
    const ty =
      dy > EPS
        ? (effective.bottom - current.y) / dy
        : dy < -EPS
        ? (effective.top - current.y) / dy
        : Number.POSITIVE_INFINITY;

    const t = Math.min(tx, ty);
    if (!Number.isFinite(t) || t <= EPS) break;

    const hitX = Math.min(effective.right, Math.max(effective.left, current.x + dx * t));
    const hitY = Math.min(effective.bottom, Math.max(effective.top, current.y + dy * t));
    const hitPoint: Point2D = { x: hitX, y: hitY };

    const hitVertical = Math.abs(tx - t) <= CORNER_EPS;
    const hitHorizontal = Math.abs(ty - t) <= CORNER_EPS;

    let wall: CushionWall;
    if (hitVertical && hitHorizontal) wall = 'CORNER';
    else if (hitVertical && dx < 0) wall = 'LEFT';
    else if (hitVertical) wall = 'RIGHT';
    else if (dy < 0) wall = 'TOP';
    else wall = 'BOTTOM';

    const cosNormal = Math.min(
      1,
      Math.max(
        0,
        wall === 'LEFT' || wall === 'RIGHT'
          ? Math.abs(dx)
          : wall === 'TOP' || wall === 'BOTTOM'
          ? Math.abs(dy)
          : Math.max(Math.abs(dx), Math.abs(dy))
      )
    );
    const incidenceAngleDeg = (Math.acos(cosNormal) * 180) / Math.PI;

    segments.push({
      segmentIndex: index,
      start: current,
      end: hitPoint,
      hitWall: wall,
      incidenceAngleDeg,
    });

    if (hitVertical) dx = -dx;
    if (hitHorizontal) dy = -dy;
    current = hitPoint;
  }

  let mirrorGuide: MirrorAimGuide | null = null;
  if (segments.length >= 2) {
    const first = segments[0];
    const second = segments[1];
    mirrorGuide = {
      wall: first.hitWall,
      bouncePoint: first.end,
      mirroredOrigin: calculateMirrorSymmetryPoint(first.start, effective, first.hitWall),
      unfoldedTargetEnd: calculateMirrorSymmetryPoint(second.end, effective, first.hitWall),
    };
  }

  return { segments, mirrorGuide, effectiveBounds: effective };
}

export default function App() {
  const { width: winW } = useWindowDimensions();
  const canvasW = Math.min(winW - 24, 680);
  const canvasH = Math.round(canvasW * 0.58);
  const pad = 28;

  const tableBounds: TableBounds = useMemo(
    () => ({
      left: pad,
      top: pad,
      right: canvasW - pad,
      bottom: canvasH - pad,
    }),
    [canvasW, canvasH]
  );

  const [maxBounces, setMaxBounces] = useState(3);
  const [ballRadius, setBallRadius] = useState(12);
  const [showMirrorGuide, setShowMirrorGuide] = useState(true);
  const [startFromTarget, setStartFromTarget] = useState(false);

  const [cuePos, setCuePos] = useState<Point2D>({
    x: pad + (canvasW - pad * 2) * 0.28,
    y: pad + (canvasH - pad * 2) * 0.65,
  });
  const [targetPos, setTargetPos] = useState<Point2D>({
    x: pad + (canvasW - pad * 2) * 0.58,
    y: pad + (canvasH - pad * 2) * 0.32,
  });

  const cueRef = useRef(cuePos);
  const targetRef = useRef(targetPos);
  const boundsRef = useRef(tableBounds);
  const radiusRef = useRef(ballRadius);
  cueRef.current = cuePos;
  targetRef.current = targetPos;
  boundsRef.current = tableBounds;
  radiusRef.current = ballRadius;

  const activeDragRef = useRef<'NONE' | 'CUE' | 'TARGET'>('NONE');
  const dragOriginRef = useRef<Point2D>({ x: 0, y: 0 });

  const panResponder = useMemo(
    () =>
      PanResponder.create({
        onStartShouldSetPanResponder: () => true,
        onMoveShouldSetPanResponder: () => true,
        onPanResponderGrant: (evt) => {
          const ne = evt.nativeEvent as typeof evt.nativeEvent & {
            offsetX?: number;
            offsetY?: number;
          };
          const locationX = ne.locationX ?? ne.offsetX ?? 0;
          const locationY = ne.locationY ?? ne.offsetY ?? 0;
          const dCue = Math.hypot(locationX - cueRef.current.x, locationY - cueRef.current.y);
          const dTarget = Math.hypot(
            locationX - targetRef.current.x,
            locationY - targetRef.current.y
          );
          const hitThreshold = 46;
          if (dCue <= hitThreshold && dCue <= dTarget) {
            activeDragRef.current = 'CUE';
            dragOriginRef.current = { ...cueRef.current };
          } else if (dTarget <= hitThreshold) {
            activeDragRef.current = 'TARGET';
            dragOriginRef.current = { ...targetRef.current };
          } else {
            activeDragRef.current = 'NONE';
          }
        },
        onPanResponderMove: (_, gesture) => {
          if (activeDragRef.current === 'NONE') return;
          const b = boundsRef.current;
          const margin = Math.max(8, radiusRef.current);
          const next: Point2D = {
            x: Math.min(
              b.right - margin,
              Math.max(b.left + margin, dragOriginRef.current.x + gesture.dx)
            ),
            y: Math.min(
              b.bottom - margin,
              Math.max(b.top + margin, dragOriginRef.current.y + gesture.dy)
            ),
          };
          if (activeDragRef.current === 'CUE') setCuePos(next);
          else setTargetPos(next);
        },
        onPanResponderRelease: () => {
          activeDragRef.current = 'NONE';
        },
        onPanResponderTerminate: () => {
          activeDragRef.current = 'NONE';
        },
      }),
    []
  );

  const pathResult = useMemo(
    () =>
      calculateBouncePath(
        cuePos,
        targetPos,
        tableBounds,
        maxBounces,
        ballRadius,
        startFromTarget
      ),
    [cuePos, targetPos, tableBounds, maxBounces, ballRadius, startFromTarget]
  );

  const firstSeg = pathResult.segments[0];
  const actualBounces = Math.max(0, pathResult.segments.length - 1);
  const drawR = Math.max(11, ballRadius);

  const resetBalls = () => {
    const w = tableBounds.right - tableBounds.left;
    const h = tableBounds.bottom - tableBounds.top;
    setCuePos({ x: tableBounds.left + w * 0.28, y: tableBounds.top + h * 0.65 });
    setTargetPos({ x: tableBounds.left + w * 0.58, y: tableBounds.top + h * 0.32 });
  };

  return (
    <SafeAreaView style={styles.root}>
      <ScrollView contentContainerStyle={styles.container}>
        <Text style={styles.title}>撞球顆星反彈軌跡模擬（1–10 段）</Text>
        <Text style={styles.subtitle}>拖曳白球（母球）與橘球（目標），即時驗證入射角＝反射角與鏡像對稱</Text>

        <View
          style={[styles.tableWrap, { width: canvasW, height: canvasH }]}
          {...panResponder.panHandlers}>
          <Svg width={canvasW} height={canvasH} pointerEvents="none">
            {/* Wooden frame */}
            <Rect
              x={tableBounds.left - 16}
              y={tableBounds.top - 16}
              width={tableBounds.right - tableBounds.left + 32}
              height={tableBounds.bottom - tableBounds.top + 32}
              rx={12}
              fill="#4A2C18"
            />
            {/* Felt surface */}
            <Rect
              x={tableBounds.left}
              y={tableBounds.top}
              width={tableBounds.right - tableBounds.left}
              height={tableBounds.bottom - tableBounds.top}
              fill="#0B5D3B"
              stroke="#18A96E"
              strokeWidth={2}
            />

            {/* 6 pockets */}
            {[tableBounds.top, tableBounds.bottom].map((py, ri) =>
              [
                tableBounds.left,
                (tableBounds.left + tableBounds.right) / 2,
                tableBounds.right,
              ].map((px, ci) => (
                <Circle key={`p-${ri}-${ci}`} cx={px} cy={py} r={11} fill="#0A0F14" />
              ))
            )}

            {/* Effective ball-center bounce bounds */}
            {ballRadius > 0 && (
              <Rect
                x={pathResult.effectiveBounds.left}
                y={pathResult.effectiveBounds.top}
                width={pathResult.effectiveBounds.right - pathResult.effectiveBounds.left}
                height={pathResult.effectiveBounds.bottom - pathResult.effectiveBounds.top}
                fill="none"
                stroke="rgba(255,255,255,0.28)"
                strokeDasharray="6,6"
                strokeWidth={1.2}
              />
            )}

            {/* Mirror symmetry guide */}
            {showMirrorGuide && pathResult.mirrorGuide && (
              <G>
                <Line
                  x1={pathResult.mirrorGuide.mirroredOrigin.x}
                  y1={pathResult.mirrorGuide.mirroredOrigin.y}
                  x2={pathResult.mirrorGuide.bouncePoint.x}
                  y2={pathResult.mirrorGuide.bouncePoint.y}
                  stroke="#C084FC"
                  strokeWidth={2}
                  strokeDasharray="6,5"
                />
                <Line
                  x1={pathResult.mirrorGuide.bouncePoint.x}
                  y1={pathResult.mirrorGuide.bouncePoint.y}
                  x2={pathResult.mirrorGuide.unfoldedTargetEnd.x}
                  y2={pathResult.mirrorGuide.unfoldedTargetEnd.y}
                  stroke="#C084FC"
                  strokeWidth={2}
                  strokeDasharray="6,5"
                />
                <Circle
                  cx={pathResult.mirrorGuide.mirroredOrigin.x}
                  cy={pathResult.mirrorGuide.mirroredOrigin.y}
                  r={5}
                  fill="#C084FC"
                />
                <Circle
                  cx={pathResult.mirrorGuide.unfoldedTargetEnd.x}
                  cy={pathResult.mirrorGuide.unfoldedTargetEnd.y}
                  r={5}
                  fill="#C084FC"
                />
              </G>
            )}

            {/* Aim connector cue -> target */}
            <Line
              x1={cuePos.x}
              y1={cuePos.y}
              x2={targetPos.x}
              y2={targetPos.y}
              stroke="rgba(255,255,255,0.5)"
              strokeWidth={2}
            />

            {/* Bounce segments */}
            {pathResult.segments.map((seg) => (
              <Line
                key={`seg-${seg.segmentIndex}`}
                x1={seg.start.x}
                y1={seg.start.y}
                x2={seg.end.x}
                y2={seg.end.y}
                stroke={BOUNCE_COLORS[seg.segmentIndex % BOUNCE_COLORS.length]}
                strokeWidth={3}
                strokeLinecap="round"
              />
            ))}

            {/* Numbered bounce badges */}
            {pathResult.segments.slice(0, -1).map((seg, idx) => (
              <G key={`badge-${idx}`}>
                <Circle cx={seg.end.x} cy={seg.end.y} r={10} fill="#0F172A" />
                <SvgText
                  x={seg.end.x}
                  y={seg.end.y + 3.5}
                  fill="#FFFFFF"
                  fontSize={10}
                  fontWeight="bold"
                  textAnchor="middle">
                  {idx + 1}
                </SvgText>
              </G>
            ))}

            {/* Cue Ball & Target Ball */}
            <Circle
              cx={cuePos.x}
              cy={cuePos.y}
              r={drawR}
              fill="#FFFFFF"
              stroke="#111827"
              strokeWidth={2}
            />
            <Circle
              cx={targetPos.x}
              cy={targetPos.y}
              r={drawR}
              fill="#F59E0B"
              stroke="#111827"
              strokeWidth={2}
            />
          </Svg>
        </View>

        {/* Stats */}
        <View style={styles.card}>
          <Text style={styles.statText}>
            {firstSeg
              ? `首段入射角：${firstSeg.incidenceAngleDeg.toFixed(1)}°（撞擊 ${firstSeg.hitWall}）｜實際彈庫：${actualBounces} 段`
              : '請拉開母球與目標球距離'}
          </Text>
        </View>

        {/* Controls */}
        <View style={styles.card}>
          <View style={styles.rowBetween}>
            <Text style={styles.label}>彈庫段數：{maxBounces} 段</Text>
            <View style={styles.row}>
              <TouchableOpacity
                style={styles.smallBtn}
                onPress={() => setMaxBounces((v) => Math.max(1, v - 1))}>
                <Text style={styles.btnText}>－</Text>
              </TouchableOpacity>
              <TouchableOpacity
                style={styles.smallBtn}
                onPress={() => setMaxBounces((v) => Math.min(10, v + 1))}>
                <Text style={styles.btnText}>＋</Text>
              </TouchableOpacity>
            </View>
          </View>

          <View style={[styles.row, { marginTop: 8, flexWrap: 'wrap', gap: 6 }]}>
            {[1, 2, 3, 5, 8, 10].map((n) => (
              <TouchableOpacity
                key={n}
                style={[styles.chip, maxBounces === n && styles.chipActive]}
                onPress={() => setMaxBounces(n)}>
                <Text style={styles.chipText}>{n} 段</Text>
              </TouchableOpacity>
            ))}
          </View>

          <View style={[styles.row, { marginTop: 12, flexWrap: 'wrap', gap: 8 }]}>
            <TouchableOpacity
              style={[styles.toggleBtn, showMirrorGuide && styles.chipActive]}
              onPress={() => setShowMirrorGuide((v) => !v)}>
              <Text style={styles.chipText}>鏡像對稱線：{showMirrorGuide ? '開' : '關'}</Text>
            </TouchableOpacity>

            <TouchableOpacity
              style={[styles.toggleBtn, startFromTarget && styles.chipActive]}
              onPress={() => setStartFromTarget((v) => !v)}>
              <Text style={styles.chipText}>起點：{startFromTarget ? '目標球' : '母球'}</Text>
            </TouchableOpacity>

            <TouchableOpacity
              style={styles.toggleBtn}
              onPress={() => setBallRadius((r) => (r === 0 ? 12 : r === 12 ? 18 : 0))}>
              <Text style={styles.chipText}>球半徑補償：{ballRadius}px</Text>
            </TouchableOpacity>

            <TouchableOpacity style={styles.resetBtn} onPress={resetBalls}>
              <Text style={styles.chipText}>重設球位</Text>
            </TouchableOpacity>
          </View>
        </View>
      </ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1, backgroundColor: '#0F172A' },
  container: { alignItems: 'center', padding: 12, paddingBottom: 28 },
  title: { color: '#F8FAFC', fontSize: 18, fontWeight: '700' },
  subtitle: { color: '#94A3B8', fontSize: 12, marginTop: 4, marginBottom: 10, textAlign: 'center' },
  tableWrap: { borderRadius: 12, overflow: 'hidden' },
  card: {
    width: '100%',
    maxWidth: 680,
    backgroundColor: '#1E293B',
    borderRadius: 12,
    padding: 12,
    marginTop: 10,
  },
  statText: { color: '#FBBF24', fontSize: 13, fontWeight: '600' },
  label: { color: '#E2E8F0', fontSize: 14, fontWeight: '600' },
  row: { flexDirection: 'row', alignItems: 'center' },
  rowBetween: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  smallBtn: {
    backgroundColor: '#334155',
    paddingHorizontal: 14,
    paddingVertical: 6,
    borderRadius: 8,
    marginLeft: 8,
  },
  btnText: { color: '#FFFFFF', fontSize: 15, fontWeight: '700' },
  chip: {
    backgroundColor: '#334155',
    paddingHorizontal: 10,
    paddingVertical: 6,
    borderRadius: 8,
  },
  chipActive: { backgroundColor: '#0284C7' },
  toggleBtn: {
    backgroundColor: '#334155',
    paddingHorizontal: 12,
    paddingVertical: 8,
    borderRadius: 8,
  },
  resetBtn: {
    backgroundColor: '#0F766E',
    paddingHorizontal: 12,
    paddingVertical: 8,
    borderRadius: 8,
  },
  chipText: { color: '#F8FAFC', fontSize: 12, fontWeight: '600' },
});
