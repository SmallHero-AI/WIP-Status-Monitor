import React, { useMemo, useRef, useState } from 'react';
import {
  Modal,
  PanResponder,
  ScrollView,
  StyleSheet,
  Text,
  TouchableOpacity,
  View,
  useWindowDimensions,
} from 'react-native';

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

function insetBounds(bounds, radius) {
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

function calculateMirrorSymmetryPoint(point, bounds, wall) {
  switch (wall) {
    case 'LEFT':
      return { x: 2 * bounds.left - point.x, y: point.y };
    case 'RIGHT':
      return { x: 2 * bounds.right - point.x, y: point.y };
    case 'TOP':
      return { x: point.x, y: 2 * bounds.top - point.y };
    case 'BOTTOM':
      return { x: point.x, y: 2 * bounds.bottom - point.y };
    default:
      return point;
  }
}

function calculateBouncePath(
  cue,
  target,
  table,
  maxBounces,
  ballRadius,
  startFromTarget
) {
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
  let current = {
    x: Math.min(effective.right - margin, Math.max(effective.left + margin, origin.x)),
    y: Math.min(effective.bottom - margin, Math.max(effective.top + margin, origin.y)),
  };

  const bounceLimit = Math.min(10, Math.max(1, Math.round(maxBounces)));
  const totalSegments = bounceLimit + 1;
  const segments = [];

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
    const hitPoint = { x: hitX, y: hitY };

    const hitVertical = Math.abs(tx - t) <= CORNER_EPS;
    const hitHorizontal = Math.abs(ty - t) <= CORNER_EPS;

    let wall;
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

  let mirrorGuide = null;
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

function clampPoint(p, bounds, margin) {
  return {
    x: Math.min(bounds.right - margin, Math.max(bounds.left + margin, p.x)),
    y: Math.min(bounds.bottom - margin, Math.max(bounds.top + margin, p.y)),
  };
}

function SegmentLine({ x1, y1, x2, y2, color, width }) {
  const dx = x2 - x1;
  const dy = y2 - y1;
  const length = Math.hypot(dx, dy);
  if (length < 0.5) return null;
  const angleDeg = (Math.atan2(dy, dx) * 180) / Math.PI;
  const cx = (x1 + x2) / 2;
  const cy = (y1 + y2) / 2;

  return (
    <View
      pointerEvents="none"
      style={{
        position: 'absolute',
        left: cx - length / 2,
        top: cy - width / 2,
        width: length,
        height: width,
        backgroundColor: color,
        borderRadius: width / 2,
        transform: [{ rotate: `${angleDeg}deg` }],
      }}
    />
  );
}

function DashedLine({ x1, y1, x2, y2, color, width }) {
  const dx = x2 - x1;
  const dy = y2 - y1;
  const length = Math.hypot(dx, dy);
  if (length < 2) return null;
  const step = 12;
  const dashLen = 6;
  const count = Math.min(90, Math.floor(length / step));
  const ux = dx / length;
  const uy = dy / length;
  const dashes = [];
  for (let i = 0; i <= count; i++) {
    const startDist = i * step;
    const endDist = Math.min(length, startDist + dashLen);
    if (endDist <= startDist) continue;
    dashes.push(
      <SegmentLine
        key={`d-${i}`}
        x1={x1 + ux * startDist}
        y1={y1 + uy * startDist}
        x2={x1 + ux * endDist}
        y2={y1 + uy * endDist}
        color={color}
        width={width}
      />
    );
  }
  return <>{dashes}</>;
}

export default function App() {
  const { width: winW, height: winH } = useWindowDimensions();
  const canvasW = Math.max(240, winW);
  const canvasH = Math.max(320, winH);
  const initPadX = 24;
  const initPadY = 56;

  const [settingsOpen, setSettingsOpen] = useState(false);
  const [maxBounces, setMaxBounces] = useState(3);
  const [ballRadius, setBallRadius] = useState(12);
  const [showMirrorGuide, setShowMirrorGuide] = useState(true);
  const [startFromTarget, setStartFromTarget] = useState(false);
  const [showPockets, setShowPockets] = useState(false);
  const [editTableSize, setEditTableSize] = useState(true);
  const [bgOpacity, setBgOpacity] = useState(0.1);

  const [tableBounds, setTableBounds] = useState({
    left: initPadX,
    top: initPadY,
    right: canvasW - initPadX,
    bottom: canvasH - initPadY,
  });

  const [cuePos, setCuePos] = useState({
    x: initPadX + (canvasW - initPadX * 2) * 0.28,
    y: initPadY + (canvasH - initPadY * 2) * 0.65,
  });
  const [targetPos, setTargetPos] = useState({
    x: initPadX + (canvasW - initPadX * 2) * 0.58,
    y: initPadY + (canvasH - initPadY * 2) * 0.32,
  });

  const cueRef = useRef(cuePos);
  const targetRef = useRef(targetPos);
  const boundsRef = useRef(tableBounds);
  const radiusRef = useRef(ballRadius);
  const editTableRef = useRef(editTableSize);
  const canvasSizeRef = useRef({ w: canvasW, h: canvasH });

  cueRef.current = cuePos;
  targetRef.current = targetPos;
  boundsRef.current = tableBounds;
  radiusRef.current = ballRadius;
  editTableRef.current = editTableSize;
  canvasSizeRef.current = { w: canvasW, h: canvasH };

  const activeDragRef = useRef('NONE');
  const dragOriginRef = useRef({ x: 0, y: 0 });
  const boundsOriginRef = useRef(tableBounds);

  const panResponder = useMemo(
    () =>
      PanResponder.create({
        onStartShouldSetPanResponder: () => true,
        onMoveShouldSetPanResponder: () => true,
        onPanResponderGrant: (evt) => {
          const ne = evt.nativeEvent || {};
          const lx = ne.locationX != null ? ne.locationX : (ne.offsetX || 0);
          const ly = ne.locationY != null ? ne.locationY : (ne.offsetY || 0);

          const b = boundsRef.current;
          const dCue = Math.hypot(lx - cueRef.current.x, ly - cueRef.current.y);
          const dTarget = Math.hypot(lx - targetRef.current.x, ly - targetRef.current.y);
          const ballThreshold = 40;

          if (dCue <= ballThreshold && dCue <= dTarget) {
            activeDragRef.current = 'CUE';
            dragOriginRef.current = { x: cueRef.current.x, y: cueRef.current.y };
            return;
          }
          if (dTarget <= ballThreshold) {
            activeDragRef.current = 'TARGET';
            dragOriginRef.current = { x: targetRef.current.x, y: targetRef.current.y };
            return;
          }

          if (editTableRef.current) {
            const cornerThreshold = 42;
            const corners = [
              { id: 'TL', x: b.left, y: b.top },
              { id: 'TR', x: b.right, y: b.top },
              { id: 'BL', x: b.left, y: b.bottom },
              { id: 'BR', x: b.right, y: b.bottom },
            ];
            let best = null;
            let bestDist = cornerThreshold;
            for (let i = 0; i < corners.length; i++) {
              const d = Math.hypot(lx - corners[i].x, ly - corners[i].y);
              if (d <= bestDist) {
                bestDist = d;
                best = corners[i].id;
              }
            }
            if (best) {
              activeDragRef.current = best;
              boundsOriginRef.current = { ...b };
              return;
            }
          }

          activeDragRef.current = 'NONE';
        },
        onPanResponderMove: (_, gesture) => {
          const mode = activeDragRef.current;
          if (mode === 'NONE') return;

          const b = boundsRef.current;
          const margin = Math.max(8, radiusRef.current);

          if (mode === 'CUE' || mode === 'TARGET') {
            const next = clampPoint(
              {
                x: dragOriginRef.current.x + gesture.dx,
                y: dragOriginRef.current.y + gesture.dy,
              },
              b,
              margin
            );
            if (mode === 'CUE') setCuePos(next);
            else setTargetPos(next);
            return;
          }

          // Allow resizing all the way to full phone screen (edgePad = 0)
          const orig = boundsOriginRef.current;
          const cw = canvasSizeRef.current.w;
          const ch = canvasSizeRef.current.h;
          const edgePad = 0;
          const minSpan = 80;

          let nextBounds = { ...orig };
          if (mode === 'TL') {
            nextBounds.left = Math.min(orig.right - minSpan, Math.max(edgePad, orig.left + gesture.dx));
            nextBounds.top = Math.min(orig.bottom - minSpan, Math.max(edgePad, orig.top + gesture.dy));
          } else if (mode === 'TR') {
            nextBounds.right = Math.max(orig.left + minSpan, Math.min(cw - edgePad, orig.right + gesture.dx));
            nextBounds.top = Math.min(orig.bottom - minSpan, Math.max(edgePad, orig.top + gesture.dy));
          } else if (mode === 'BL') {
            nextBounds.left = Math.min(orig.right - minSpan, Math.max(edgePad, orig.left + gesture.dx));
            nextBounds.bottom = Math.max(orig.top + minSpan, Math.min(ch - edgePad, orig.bottom + gesture.dy));
          } else if (mode === 'BR') {
            nextBounds.right = Math.max(orig.left + minSpan, Math.min(cw - edgePad, orig.right + gesture.dx));
            nextBounds.bottom = Math.max(orig.top + minSpan, Math.min(ch - edgePad, orig.bottom + gesture.dy));
          }

          setTableBounds(nextBounds);
          setCuePos((prev) => clampPoint(prev, nextBounds, margin));
          setTargetPos((prev) => clampPoint(prev, nextBounds, margin));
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
  const drawR = Math.max(11, ballRadius);
  const tableW = tableBounds.right - tableBounds.left;
  const tableH = tableBounds.bottom - tableBounds.top;

  const setFullScreenTable = () => {
    const full = { left: 0, top: 0, right: canvasW, bottom: canvasH };
    const margin = Math.max(8, ballRadius);
    setTableBounds(full);
    setCuePos((prev) => clampPoint(prev, full, margin));
    setTargetPos((prev) => clampPoint(prev, full, margin));
  };

  const resetAll = () => {
    const defBounds = {
      left: initPadX,
      top: initPadY,
      right: canvasW - initPadX,
      bottom: canvasH - initPadY,
    };
    const w = defBounds.right - defBounds.left;
    const h = defBounds.bottom - defBounds.top;
    setTableBounds(defBounds);
    setCuePos({ x: defBounds.left + w * 0.28, y: defBounds.top + h * 0.65 });
    setTargetPos({ x: defBounds.left + w * 0.58, y: defBounds.top + h * 0.32 });
  };

  const cycleOpacity = () => {
    setBgOpacity((v) => (v <= 0.02 ? 0.1 : v <= 0.18 ? 0.3 : 0.02));
  };

  return (
    <View style={styles.root}>
      {/* Full-screen interactive table canvas */}
      <View
        style={[styles.canvas, { width: canvasW, height: canvasH }]}
        {...panResponder.panHandlers}>
        {/* Near-transparent table surface */}
        <View
          pointerEvents="none"
          style={{
            position: 'absolute',
            left: tableBounds.left,
            top: tableBounds.top,
            width: tableW,
            height: tableH,
            backgroundColor: `rgba(16, 185, 129, ${bgOpacity})`,
            borderWidth: 2,
            borderColor: 'rgba(56, 189, 248, 0.85)',
          }}
        />

        {/* Effective ball-center bounce boundary */}
        {ballRadius > 0 && (
          <View
            pointerEvents="none"
            style={{
              position: 'absolute',
              left: pathResult.effectiveBounds.left,
              top: pathResult.effectiveBounds.top,
              width: pathResult.effectiveBounds.right - pathResult.effectiveBounds.left,
              height: pathResult.effectiveBounds.bottom - pathResult.effectiveBounds.top,
              borderWidth: 1,
              borderStyle: 'dashed',
              borderColor: 'rgba(255,255,255,0.28)',
            }}
          />
        )}

        {/* Optional 6 Pockets */}
        {showPockets &&
          [tableBounds.top, tableBounds.bottom].map((py, ri) =>
            [tableBounds.left, tableBounds.left + tableW / 2, tableBounds.right].map((px, ci) => (
              <View
                key={`p-${ri}-${ci}`}
                pointerEvents="none"
                style={{
                  position: 'absolute',
                  left: px - 10,
                  top: py - 10,
                  width: 20,
                  height: 20,
                  borderRadius: 10,
                  backgroundColor: 'rgba(10, 15, 20, 0.85)',
                  borderWidth: 1,
                  borderColor: 'rgba(255,255,255,0.35)',
                }}
              />
            ))
          )}

        {/* Mirror symmetry dashed guide */}
        {showMirrorGuide && pathResult.mirrorGuide && (
          <View pointerEvents="none" style={StyleSheet.absoluteFill}>
            <DashedLine
              x1={pathResult.mirrorGuide.mirroredOrigin.x}
              y1={pathResult.mirrorGuide.mirroredOrigin.y}
              x2={pathResult.mirrorGuide.bouncePoint.x}
              y2={pathResult.mirrorGuide.bouncePoint.y}
              color="#C084FC"
              width={2}
            />
            <DashedLine
              x1={pathResult.mirrorGuide.bouncePoint.x}
              y1={pathResult.mirrorGuide.bouncePoint.y}
              x2={pathResult.mirrorGuide.unfoldedTargetEnd.x}
              y2={pathResult.mirrorGuide.unfoldedTargetEnd.y}
              color="#C084FC"
              width={2}
            />
            <View
              style={{
                position: 'absolute',
                left: pathResult.mirrorGuide.mirroredOrigin.x - 5,
                top: pathResult.mirrorGuide.mirroredOrigin.y - 5,
                width: 10,
                height: 10,
                borderRadius: 5,
                backgroundColor: '#C084FC',
              }}
            />
            <View
              style={{
                position: 'absolute',
                left: pathResult.mirrorGuide.unfoldedTargetEnd.x - 5,
                top: pathResult.mirrorGuide.unfoldedTargetEnd.y - 5,
                width: 10,
                height: 10,
                borderRadius: 5,
                backgroundColor: '#C084FC',
              }}
            />
          </View>
        )}

        {/* Aiming line cue -> target */}
        <SegmentLine
          x1={cuePos.x}
          y1={cuePos.y}
          x2={targetPos.x}
          y2={targetPos.y}
          color="rgba(255,255,255,0.45)"
          width={2}
        />

        {/* Bounce segments */}
        {pathResult.segments.map((seg) => (
          <SegmentLine
            key={`seg-${seg.segmentIndex}`}
            x1={seg.start.x}
            y1={seg.start.y}
            x2={seg.end.x}
            y2={seg.end.y}
            color={BOUNCE_COLORS[seg.segmentIndex % BOUNCE_COLORS.length]}
            width={3}
          />
        ))}

        {/* Numbered bounce badges */}
        {pathResult.segments.slice(0, -1).map((seg, idx) => (
          <View
            key={`badge-${idx}`}
            pointerEvents="none"
            style={{
              position: 'absolute',
              left: seg.end.x - 10,
              top: seg.end.y - 10,
              width: 20,
              height: 20,
              borderRadius: 10,
              backgroundColor: '#0F172A',
              alignItems: 'center',
              justifyContent: 'center',
            }}>
            <Text style={{ color: '#FFFFFF', fontSize: 10, fontWeight: '700' }}>
              {idx + 1}
            </Text>
          </View>
        ))}

        {/* 4 Corner Resize Handles (inset slightly inside if at screen edge so always grabbable) */}
        {editTableSize &&
          [
            { k: 'TL', x: tableBounds.left, y: tableBounds.top },
            { k: 'TR', x: tableBounds.right, y: tableBounds.top },
            { k: 'BL', x: tableBounds.left, y: tableBounds.bottom },
            { k: 'BR', x: tableBounds.right, y: tableBounds.bottom },
          ].map((c) => {
            const drawX = Math.min(canvasW - 12, Math.max(12, c.x));
            const drawY = Math.min(canvasH - 12, Math.max(12, c.y));
            return (
              <View
                key={c.k}
                pointerEvents="none"
                style={{
                  position: 'absolute',
                  left: drawX - 10,
                  top: drawY - 10,
                  width: 20,
                  height: 20,
                  borderRadius: 10,
                  backgroundColor: '#38BDF8',
                  borderWidth: 2,
                  borderColor: '#0F172A',
                }}
              />
            );
          })}

        {/* Cue Ball */}
        <View
          pointerEvents="none"
          style={{
            position: 'absolute',
            left: cuePos.x - drawR,
            top: cuePos.y - drawR,
            width: drawR * 2,
            height: drawR * 2,
            borderRadius: drawR,
            backgroundColor: 'rgba(255,255,255,0.9)',
            borderWidth: 2,
            borderColor: '#111827',
          }}
        />

        {/* Target Ball */}
        <View
          pointerEvents="none"
          style={{
            position: 'absolute',
            left: targetPos.x - drawR,
            top: targetPos.y - drawR,
            width: drawR * 2,
            height: drawR * 2,
            borderRadius: drawR,
            backgroundColor: 'rgba(245,158,11,0.9)',
            borderWidth: 2,
            borderColor: '#111827',
          }}
        />
      </View>

      {/* Single compact floating Settings button */}
      <TouchableOpacity
        style={styles.floatingTrigger}
        activeOpacity={0.85}
        onPress={() => setSettingsOpen(true)}>
        <Text style={styles.floatingTriggerText}>
          ⚙ 設定｜{maxBounces}段{firstSeg ? ` • ${firstSeg.incidenceAngleDeg.toFixed(1)}°` : ''}
        </Text>
      </TouchableOpacity>

      {/* Popup Settings Modal */}
      <Modal
        visible={settingsOpen}
        transparent
        animationType="fade"
        onRequestClose={() => setSettingsOpen(false)}>
        <View style={styles.modalBackdrop}>
          <View style={styles.modalCard}>
            <View style={styles.rowBetween}>
              <Text style={styles.modalTitle}>顆星軌跡參數設定</Text>
              <TouchableOpacity
                style={styles.closeBtn}
                onPress={() => setSettingsOpen(false)}>
                <Text style={styles.chipText}>完成</Text>
              </TouchableOpacity>
            </View>

            <ScrollView style={{ maxHeight: canvasH * 0.72 }}>
              <Text style={styles.statText}>
                {firstSeg
                  ? `首段入射角：${firstSeg.incidenceAngleDeg.toFixed(1)}°（${firstSeg.hitWall}）｜框線：${Math.round(tableW)}×${Math.round(tableH)}`
                  : '請拉開母球與目標球距離'}
              </Text>

              <View style={[styles.rowBetween, { marginTop: 12 }]}>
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

              <View style={[styles.row, styles.wrapRow]}>
                {[1, 2, 3, 4, 5, 6, 7, 8, 9, 10].map((n) => (
                  <TouchableOpacity
                    key={n}
                    style={[styles.chip, maxBounces === n && styles.chipActive]}
                    onPress={() => setMaxBounces(n)}>
                    <Text style={styles.chipText}>{n}段</Text>
                  </TouchableOpacity>
                ))}
              </View>

              <View style={[styles.row, styles.wrapRowTop]}>
                <TouchableOpacity
                  style={[styles.toggleBtn, editTableSize && styles.chipActive]}
                  onPress={() => setEditTableSize((v) => !v)}>
                  <Text style={styles.chipText}>調整框線：{editTableSize ? '開' : '關'}</Text>
                </TouchableOpacity>

                <TouchableOpacity style={styles.toggleBtn} onPress={setFullScreenTable}>
                  <Text style={styles.chipText}>框線設為全螢幕</Text>
                </TouchableOpacity>

                <TouchableOpacity
                  style={[styles.toggleBtn, showPockets && styles.chipActive]}
                  onPress={() => setShowPockets((v) => !v)}>
                  <Text style={styles.chipText}>6 個袋口：{showPockets ? '開' : '關'}</Text>
                </TouchableOpacity>

                <TouchableOpacity style={styles.toggleBtn} onPress={cycleOpacity}>
                  <Text style={styles.chipText}>背景透明：{Math.round(bgOpacity * 100)}%</Text>
                </TouchableOpacity>

                <TouchableOpacity
                  style={[styles.toggleBtn, showMirrorGuide && styles.chipActive]}
                  onPress={() => setShowMirrorGuide((v) => !v)}>
                  <Text style={styles.chipText}>鏡像線：{showMirrorGuide ? '開' : '關'}</Text>
                </TouchableOpacity>

                <TouchableOpacity
                  style={[styles.toggleBtn, startFromTarget && styles.chipActive]}
                  onPress={() => setStartFromTarget((v) => !v)}>
                  <Text style={styles.chipText}>起點：{startFromTarget ? '目標球' : '母球'}</Text>
                </TouchableOpacity>

                <TouchableOpacity
                  style={styles.toggleBtn}
                  onPress={() => setBallRadius((r) => (r === 0 ? 12 : r === 12 ? 18 : 0))}>
                  <Text style={styles.chipText}>球半徑：{ballRadius}px</Text>
                </TouchableOpacity>

                <TouchableOpacity style={styles.resetBtn} onPress={resetAll}>
                  <Text style={styles.chipText}>重設全部</Text>
                </TouchableOpacity>
              </View>
            </ScrollView>
          </View>
        </View>
      </Modal>
    </View>
  );
}

const styles = StyleSheet.create({
  root: {
    flex: 1,
    backgroundColor: '#0F172A',
  },
  canvas: {
    position: 'relative',
  },
  floatingTrigger: {
    position: 'absolute',
    bottom: 18,
    alignSelf: 'center',
    backgroundColor: 'rgba(15, 23, 42, 0.88)',
    borderColor: '#38BDF8',
    borderWidth: 1.5,
    borderRadius: 999,
    paddingHorizontal: 18,
    paddingVertical: 10,
  },
  floatingTriggerText: {
    color: '#F8FAFC',
    fontSize: 13,
    fontWeight: '700',
  },
  modalBackdrop: {
    flex: 1,
    backgroundColor: 'rgba(0, 0, 0, 0.55)',
    justifyContent: 'center',
    alignItems: 'center',
    padding: 16,
  },
  modalCard: {
    width: '100%',
    maxWidth: 420,
    backgroundColor: '#1E293B',
    borderRadius: 16,
    borderWidth: 1,
    borderColor: 'rgba(56, 189, 248, 0.45)',
    padding: 16,
  },
  modalTitle: {
    color: '#F8FAFC',
    fontSize: 16,
    fontWeight: '700',
  },
  closeBtn: {
    backgroundColor: '#0284C7',
    paddingHorizontal: 14,
    paddingVertical: 6,
    borderRadius: 8,
  },
  statText: {
    color: '#FBBF24',
    fontSize: 12,
    fontWeight: '600',
    marginTop: 8,
  },
  label: { color: '#E2E8F0', fontSize: 14, fontWeight: '600' },
  row: { flexDirection: 'row', alignItems: 'center' },
  rowBetween: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  wrapRow: { marginTop: 8, flexWrap: 'wrap', gap: 6 },
  wrapRowTop: { marginTop: 12, flexWrap: 'wrap', gap: 8 },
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
```
