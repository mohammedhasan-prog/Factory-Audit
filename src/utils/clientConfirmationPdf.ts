import {
  AuditAction,
  AuditLog,
  Client,
  ClientStatus,
  LedgerEntryType,
  getClientStatus,
  getCompletionPercent,
  getLotsPending,
} from '../types/models';
import { formatCompactDateTime, formatNumber, formatShortDate } from './format';

const PAGE_WIDTH = 595; // A4 width in PostScript points (72 dpi)
const PAGE_HEIGHT = 842; // A4 height in PostScript points
const MARGIN_X = 36;
const CONTENT_WIDTH = PAGE_WIDTH - MARGIN_X * 2;
const BOTTOM_LIMIT = 56;

type Rgb = readonly [number, number, number];

const NAVY: Rgb = [26 / 255, 43 / 255, 76 / 255];
const TEAL_OUTWARD: Rgb = [15 / 255, 76 / 255, 92 / 255];
const WHITE: Rgb = [1, 1, 1];
const SLATE: Rgb = [30 / 255, 41 / 255, 59 / 255];
const MUTED: Rgb = [100 / 255, 116 / 255, 139 / 255];
const HEADER_SUB: Rgb = [203 / 255, 213 / 255, 225 / 255];
const BORDER: Rgb = [203 / 255, 213 / 255, 225 / 255];
const SURFACE: Rgb = [248 / 255, 250 / 255, 252 / 255];
const TRACK: Rgb = [226 / 255, 232 / 255, 240 / 255];
const MARKA_BAND: Rgb = [224 / 255, 231 / 255, 255 / 255];
const GREEN: Rgb = [22 / 255, 163 / 255, 74 / 255];
const GREEN_SOFT: Rgb = [220 / 255, 252 / 255, 231 / 255];
const AMBER: Rgb = [217 / 255, 119 / 255, 6 / 255];
const AMBER_SOFT: Rgb = [254 / 255, 243 / 255, 199 / 255];
const AMBER_DARK: Rgb = [146 / 255, 64 / 255, 14 / 255];

function formatShortRegisterDate(epochMillis: number): string {
  const d = new Date(epochMillis);
  return `${d.getDate()}.${d.getMonth() + 1}.${String(d.getFullYear()).slice(-2)}`;
}

/**
 * Sanitizes text to safe WinAnsi / ASCII printable characters for PDF Type1 Helvetica.
 */
function sanitizePdfText(raw: string): string {
  return raw
    .replace(/→/g, '->')
    .replace(/[—–]/g, '-')
    .replace(/·/g, '|')
    .replace(/[“”]/g, '"')
    .replace(/[‘’]/g, "'")
    .replace(/…/g, '...')
    .replace(/[^\x20-\x7E]/g, ' ');
}

function escapePdfString(raw: string): string {
  return sanitizePdfText(raw)
    .replace(/\\/g, '\\\\')
    .replace(/\(/g, '\\(')
    .replace(/\)/g, '\\)');
}

function estimateTextWidth(text: string, fontSize: number, bold = false): number {
  const safe = sanitizePdfText(text);
  const factor = bold ? 0.56 : 0.52;
  let width = 0;
  for (let i = 0; i < safe.length; i += 1) {
    const ch = safe[i];
    if ('ilI.,;:\'"|! '.includes(ch)) {
      width += fontSize * 0.28;
    } else if ('mwMW@%'.includes(ch)) {
      width += fontSize * 0.78;
    } else if (ch >= 'A' && ch <= 'Z') {
      width += fontSize * (bold ? 0.64 : 0.6);
    } else {
      width += fontSize * factor;
    }
  }
  return width;
}

function ellipsize(text: string, fontSize: number, maxWidth: number, bold = false): string {
  const safe = sanitizePdfText(text);
  if (estimateTextWidth(safe, fontSize, bold) <= maxWidth) return safe;
  let end = safe.length;
  while (end > 1 && estimateTextWidth(`${safe.slice(0, end)}...`, fontSize, bold) > maxWidth) {
    end -= 1;
  }
  return `${safe.slice(0, end)}...`;
}

function wrapText(text: string, fontSize: number, maxWidth: number, bold = false): string[] {
  const cleaned = sanitizePdfText(text).replace(/\r\n/g, '\n').replace(/\r/g, '\n');
  const lines: string[] = [];

  for (const paragraph of cleaned.split('\n')) {
    const trimmed = paragraph.trim();
    if (!trimmed) {
      lines.push('');
      continue;
    }
    const words = trimmed.split(/\s+/);
    let current = '';
    for (const word of words) {
      const candidate = current ? `${current} ${word}` : word;
      if (estimateTextWidth(candidate, fontSize, bold) <= maxWidth) {
        current = candidate;
      } else {
        if (current) lines.push(current);
        if (estimateTextWidth(word, fontSize, bold) > maxWidth) {
          let start = 0;
          while (start < word.length) {
            let end = word.length;
            while (
              end > start + 1 &&
              estimateTextWidth(word.slice(start, end), fontSize, bold) > maxWidth
            ) {
              end -= 1;
            }
            lines.push(word.slice(start, end));
            start = end;
          }
          current = '';
        } else {
          current = word;
        }
      }
    }
    if (current) lines.push(current);
  }
  return lines.length > 0 ? lines : ['-'];
}

function formatActionLabel(action: AuditAction): string {
  switch (action) {
    case AuditAction.CLIENT_CREATED:
      return 'Client Created';
    case AuditAction.CLIENT_EDITED:
      return 'Client Edited';
    case AuditAction.LOTS_SENT_CHANGED:
      return 'Lots Sent Updated';
    case AuditAction.LOTS_PROCESSED_CHANGED:
      return 'Lots Processed';
    case AuditAction.CLIENT_DELETED:
      return 'Client Deleted';
  }
}

function formatChangeValue(log: AuditLog): string {
  const oldVal = log.oldValue?.trim();
  const newVal = log.newValue?.trim();
  if (oldVal && newVal) return `${oldVal} -> ${newVal}`;
  if (newVal) return newVal;
  if (oldVal) return oldVal;
  return '-';
}

function fmt(n: number): string {
  return Number(n.toFixed(2)).toString();
}

function rgbFill([r, g, b]: Rgb): string {
  return `${fmt(r)} ${fmt(g)} ${fmt(b)} rg`;
}

function rgbStroke([r, g, b]: Rgb): string {
  return `${fmt(r)} ${fmt(g)} ${fmt(b)} RG`;
}

/**
 * Helper drawing commands using top-down coordinates (y = 0 at top of A4 page)
 * automatically converted to PDF bottom-up coordinates.
 */
class PageBuilder {
  private ops: string[] = [];

  private toPdfY(topY: number): number {
    return PAGE_HEIGHT - topY;
  }

  fillRect(x: number, y: number, w: number, h: number, color: Rgb) {
    this.ops.push(`${rgbFill(color)} ${fmt(x)} ${fmt(this.toPdfY(y + h))} ${fmt(w)} ${fmt(h)} re f`);
  }

  strokeRect(x: number, y: number, w: number, h: number, color: Rgb, lineWidth = 0.8) {
    this.ops.push(
      `${fmt(lineWidth)} w ${rgbStroke(color)} ${fmt(x)} ${fmt(this.toPdfY(y + h))} ${fmt(w)} ${fmt(h)} re S`,
    );
  }

  line(x1: number, y1: number, x2: number, y2: number, color: Rgb, lineWidth = 0.8) {
    this.ops.push(
      `${fmt(lineWidth)} w ${rgbStroke(color)} ${fmt(x1)} ${fmt(this.toPdfY(y1))} m ${fmt(x2)} ${fmt(this.toPdfY(y2))} l S`,
    );
  }

  text(
    str: string,
    x: number,
    baselineTopY: number,
    size: number,
    color: Rgb,
    opts?: { bold?: boolean; align?: 'left' | 'right' | 'center' },
  ) {
    const bold = opts?.bold ?? false;
    const align = opts?.align ?? 'left';
    const font = bold ? '/F2' : '/F1';
    let drawX = x;
    if (align === 'right') {
      drawX = x - estimateTextWidth(str, size, bold);
    } else if (align === 'center') {
      drawX = x - estimateTextWidth(str, size, bold) / 2;
    }
    this.ops.push(
      `BT ${font} ${fmt(size)} Tf ${rgbFill(color)} 1 0 0 1 ${fmt(drawX)} ${fmt(this.toPdfY(baselineTopY))} Tm (${escapePdfString(str)}) Tj ET`,
    );
  }

  toContentStream(): string {
    return this.ops.join('\n');
  }
}

export function buildClientConfirmationPdfBytes(
  client: Client,
  logs: AuditLog[],
  generatedAtMillis: number = Date.now(),
): Uint8Array {
  const status = getClientStatus(client);
  const pending = getLotsPending(client);
  const percent = getCompletionPercent(client);

  const statusColor: Rgb =
    status === ClientStatus.COMPLETED
      ? GREEN
      : status === ClientStatus.IN_PROGRESS
        ? AMBER
        : MUTED;
  const statusLabel =
    status === ClientStatus.COMPLETED
      ? 'COMPLETED'
      : status === ClientStatus.IN_PROGRESS
        ? 'IN PROGRESS'
        : 'NOT STARTED';

  const dateStamp = new Date(generatedAtMillis).toISOString().slice(0, 10).replace(/-/g, '');
  const shortId = client.id.replace(/[^A-Za-z0-9]/g, '').slice(0, 6).toUpperCase() || 'CLIENT';
  const docRef = `FA-CONF-${dateStamp}-${shortId}`;
  const generatedFormatted = formatCompactDateTime(generatedAtMillis);

  const pages: PageBuilder[] = [];
  let page = new PageBuilder();
  let pageNumber = 1;
  let y = 0;

  const drawFooter = (p: PageBuilder, num: number) => {
    p.line(MARGIN_X, PAGE_HEIGHT - 38, PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 38, BORDER, 0.75);
    p.text(
      `Factory Audit | Client Lot Confirmation (${docRef})`,
      MARGIN_X,
      PAGE_HEIGHT - 22,
      8,
      MUTED,
    );
    p.text(`Page ${num}`, PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 22, 8, MUTED, { align: 'right' });
  };

  const startNextPage = () => {
    drawFooter(page, pageNumber);
    pages.push(page);
    pageNumber += 1;
    page = new PageBuilder();
    page.fillRect(0, 0, PAGE_WIDTH, 44, NAVY);
    page.text('FACTORY AUDIT - CLIENT LOT CONFIRMATION', MARGIN_X, 27, 11.5, WHITE, { bold: true });
    page.text(docRef, PAGE_WIDTH - MARGIN_X, 27, 9, WHITE, { align: 'right' });
    y = 64;
  };

  const ensureSpace = (needed: number) => {
    if (y + needed > PAGE_HEIGHT - BOTTOM_LIMIT) {
      startNextPage();
    }
  };

  // 1. Header Banner
  page.fillRect(0, 0, PAGE_WIDTH, 84, NAVY);
  page.text('FACTORY AUDIT', MARGIN_X, 38, 18, WHITE, { bold: true });
  page.text('CLIENT LOT CONFIRMATION REPORT', MARGIN_X, 56, 9.5, HEADER_SUB);
  page.text(`Ref: ${docRef}`, PAGE_WIDTH - MARGIN_X, 36, 9, WHITE, { align: 'right' });
  page.text(`Generated: ${generatedFormatted}`, PAGE_WIDTH - MARGIN_X, 52, 9, WHITE, {
    align: 'right',
  });
  y = 104;

  // 2. Client Information Card
  const infoHeight = 116;
  page.fillRect(MARGIN_X, y, CONTENT_WIDTH, infoHeight, SURFACE);
  page.strokeRect(MARGIN_X, y, CONTENT_WIDTH, infoHeight, BORDER, 0.8);

  const col1X = MARGIN_X + 14;
  const col2X = MARGIN_X + 270;

  page.text('CLIENT / FIRM NAME', col1X, y + 20, 8.5, MUTED, { bold: true });
  page.text(ellipsize(client.firmName, 11, 240, true), col1X, y + 36, 11, SLATE, { bold: true });

  page.text('CONTACT PERSON', col1X, y + 56, 8.5, MUTED, { bold: true });
  page.text(ellipsize(client.personName, 9.5, 240), col1X, y + 72, 9.5, SLATE);

  page.text('LR NUMBER (TRANSPORT ID)', col1X, y + 92, 8.5, MUTED, { bold: true });
  page.text(
    ellipsize(client.lrNumber?.trim() ? client.lrNumber : '-', 9.5, 240),
    col1X,
    y + 106,
    9.5,
    SLATE,
  );

  page.text('CLIENT REGISTERED DATE', col2X, y + 20, 8.5, MUTED, { bold: true });
  page.text(formatShortDate(client.createdAt), col2X, y + 36, 9.5, SLATE);

  page.text('CURRENT STATUS', col2X, y + 56, 8.5, MUTED, { bold: true });
  page.fillRect(col2X, y + 61, 94, 16, statusColor);
  page.text(statusLabel, col2X + 47, y + 72, 8, WHITE, { bold: true, align: 'center' });

  y += infoHeight + 20;

  // 3. Party Stock Summary KPI Boxes & Progress Bar
  const isSettledNil = client.lotsSent > 0 && pending === 0;
  const balanceDisplay = isSettledNil ? 'NIL' : formatNumber(pending);
  const balanceColor: Rgb = isSettledNil ? GREEN : AMBER;

  page.text('PARTY STOCK SUMMARY', MARGIN_X, y, 11.5, NAVY, { bold: true });
  y += 10;

  const cardGap = 12;
  const cardWidth = (CONTENT_WIDTH - cardGap * 2) / 3;
  const cardHeight = 64;
  const metrics: Array<{ title: string; count: string; color: Rgb }> = [
    { title: 'INWARD THAN (LR)', count: formatNumber(client.lotsSent), color: NAVY },
    { title: 'OUTWARD THAN (CH.)', count: formatNumber(client.lotsProcessed), color: GREEN },
    { title: 'CLOSING BALANCE', count: balanceDisplay, color: balanceColor },
  ];

  metrics.forEach((m, idx) => {
    const left = MARGIN_X + idx * (cardWidth + cardGap);
    page.fillRect(left, y, cardWidth, cardHeight, WHITE);
    page.strokeRect(left, y, cardWidth, cardHeight, BORDER, 0.8);
    page.fillRect(left + 0.8, y + 0.8, cardWidth - 1.6, 4.5, m.color);
    page.text(m.title, left + 12, y + 24, 8.5, MUTED, { bold: true });
    page.text(m.count, left + 12, y + 50, 20, m.color, { bold: true });
  });
  y += cardHeight + 14;

  page.text(
    `Dispatch Progress: ${percent}% (${formatNumber(client.lotsProcessed)} of ${formatNumber(client.lotsSent)} Than dispatched)`,
    MARGIN_X,
    y,
    9.5,
    SLATE,
  );
  y += 8;

  page.fillRect(MARGIN_X, y, CONTENT_WIDTH, 10, TRACK);
  const ratio = client.lotsSent > 0 ? Math.min(1, Math.max(0, client.lotsProcessed / client.lotsSent)) : 0;
  if (ratio > 0) {
    page.fillRect(MARGIN_X, y, Math.max(8, CONTENT_WIDTH * ratio), 10, statusColor);
  }
  y += 28;

  // 3a. Marka-Wise Two-Column Party Ledger Register (Inward LR | Outward Challan + Running BAL.)
  const ledgerEntries = client.ledgerEntries ?? [];
  if (ledgerEntries.length > 0) {
    const bucketMap = new Map<string, { displayName: string; entries: typeof ledgerEntries }>();
    for (const q of client.qualityLots ?? []) {
      const clean = q.qualityName.trim();
      if (clean && !bucketMap.has(clean.toLowerCase())) {
        bucketMap.set(clean.toLowerCase(), { displayName: clean, entries: [] });
      }
    }
    for (const entry of ledgerEntries) {
      const clean = entry.marka.trim() || 'General';
      const key = clean.toLowerCase();
      let bucket = bucketMap.get(key);
      if (!bucket) {
        bucket = { displayName: clean, entries: [] };
        bucketMap.set(key, bucket);
      }
      bucket.entries.push(entry);
    }
    const markaBuckets = Array.from(bucketMap.values()).filter((b) => b.entries.length > 0);

    if (markaBuckets.length > 0) {
      ensureSpace(108);
      page.text(
        'PARTY LEDGER REGISTER - MARKA-WISE (INWARD | OUTWARD)',
        MARGIN_X,
        y,
        11,
        NAVY,
        { bold: true },
      );
      y += 10;

      const halfWidthLeft = 252;
      const halfWidthRight = CONTENT_WIDTH - halfWidthLeft;
      const midX = MARGIN_X + halfWidthLeft;
      const inDateW = 46;
      const inRefW = 156;

      const outDateW = 46;
      const outRefW = 121;
      const outBalW = 52;

      const drawTopInwardOutwardHeader = () => {
        page.fillRect(MARGIN_X, y, halfWidthLeft, 19, NAVY);
        page.fillRect(midX, y, halfWidthRight, 19, TEAL_OUTWARD);
        page.text('INWARD (L.R. / MAAL AAYA)', MARGIN_X + 6, y + 13, 8.5, WHITE, { bold: true });
        page.text('OUTWARD (CHALLAN DISPATCH)', midX + 6, y + 13, 8.5, WHITE, { bold: true });
        page.line(midX, y, midX, y + 19, WHITE, 0.8);
        y += 19;
      };

      const drawMarkaSectionHeader = (
        markaLabel: string,
        markaBalText: string,
        markaIsNil: boolean,
      ) => {
        page.fillRect(MARGIN_X, y, CONTENT_WIDTH, 19, MARKA_BAND);
        page.strokeRect(MARGIN_X, y, CONTENT_WIDTH, 19, NAVY, 0.8);
        page.line(midX, y, midX, y + 19, NAVY, 0.9);

        const cleanUpper = markaLabel.toUpperCase();
        page.text(
          ellipsize(`MARKA - ${cleanUpper}`, 9, halfWidthLeft - 14, true),
          MARGIN_X + 6,
          y + 13,
          9,
          NAVY,
          { bold: true },
        );
        const balBadgeW = estimateTextWidth(markaBalText, 8.5, true) + 12;
        page.text(
          ellipsize(`MARKA - ${cleanUpper}`, 9, halfWidthRight - balBadgeW - 10, true),
          midX + 6,
          y + 13,
          9,
          NAVY,
          { bold: true },
        );
        page.text(markaBalText, PAGE_WIDTH - MARGIN_X - 6, y + 13, 8.5, markaIsNil ? GREEN : AMBER, {
          bold: true,
          align: 'right',
        });
        y += 19;

        page.fillRect(MARGIN_X, y, CONTENT_WIDTH, 17, TRACK);
        page.line(MARGIN_X, y + 17, PAGE_WIDTH - MARGIN_X, y + 17, BORDER, 0.7);
        page.line(MARGIN_X, y, MARGIN_X, y + 17, BORDER, 0.7);
        page.line(PAGE_WIDTH - MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 17, BORDER, 0.7);
        page.line(midX, y, midX, y + 17, NAVY, 0.9);

        let lx = MARGIN_X + 5;
        page.text('DATE', lx, y + 11.5, 7.5, NAVY, { bold: true });
        lx += inDateW;
        page.text('L.R. NO.', lx, y + 11.5, 7.5, NAVY, { bold: true });
        page.text('THAN', midX - 6, y + 11.5, 7.5, NAVY, { bold: true, align: 'right' });

        let rx = midX + 6;
        page.text('DATE', rx, y + 11.5, 7.5, NAVY, { bold: true });
        rx += outDateW;
        page.text('CH. NO.', rx, y + 11.5, 7.5, NAVY, { bold: true });
        page.text('THAN', PAGE_WIDTH - MARGIN_X - outBalW - 6, y + 11.5, 7.5, NAVY, {
          bold: true,
          align: 'right',
        });
        page.text('BAL.', PAGE_WIDTH - MARGIN_X - 6, y + 11.5, 7.5, NAVY, {
          bold: true,
          align: 'right',
        });
        y += 17;
      };

      markaBuckets.forEach((bucket, bucketIdx) => {
        const markaChrono = [...bucket.entries].sort(
          (a, b) =>
            a.date - b.date ||
            (a.type === LedgerEntryType.INWARD ? 0 : 1) -
              (b.type === LedgerEntryType.INWARD ? 0 : 1) ||
            a.createdAt - b.createdAt,
        );
        const runningBalanceByOutwardId = new Map<string, number>();
        let runningBal = 0;
        for (const entry of markaChrono) {
          if (entry.type === LedgerEntryType.INWARD) {
            runningBal += entry.than;
          } else {
            runningBal -= entry.than;
            runningBalanceByOutwardId.set(entry.id, Math.max(0, runningBal));
          }
        }

        const groupInward = bucket.entries
          .filter((e) => e.type === LedgerEntryType.INWARD)
          .sort((a, b) => a.date - b.date || a.createdAt - b.createdAt);
        const groupOutward = bucket.entries
          .filter((e) => e.type === LedgerEntryType.OUTWARD)
          .sort((a, b) => a.date - b.date || a.createdAt - b.createdAt);

        const markaInwardTotal = groupInward.reduce((sum, e) => sum + e.than, 0);
        const markaOutwardTotal = groupOutward.reduce((sum, e) => sum + e.than, 0);
        const markaBalance = Math.max(0, markaInwardTotal - markaOutwardTotal);
        const markaNil = markaInwardTotal > 0 && markaBalance === 0;
        const markaBalTag = markaNil ? 'NIL' : `Bal: ${formatNumber(markaBalance)}`;

        const pageBeforeSection = pageNumber;
        ensureSpace(108);
        if (bucketIdx === 0 || pageNumber !== pageBeforeSection) {
          drawTopInwardOutwardHeader();
        }
        drawMarkaSectionHeader(bucket.displayName, markaBalTag, markaNil);

        const rowCount = Math.max(1, groupInward.length, groupOutward.length);
        for (let i = 0; i < rowCount; i += 1) {
          const inRow = groupInward[i];
          const outRow = groupOutward[i];

          const inRefLines = inRow ? wrapText(inRow.refNumber || '-', 8, inRefW - 6) : [];
          const outRefLines = outRow ? wrapText(outRow.refNumber || '-', 8, outRefW - 6) : [];

          const maxLines = Math.max(1, inRefLines.length, outRefLines.length);
          const rowH = maxLines * 11 + 9;

          if (y + rowH > PAGE_HEIGHT - BOTTOM_LIMIT) {
            startNextPage();
            drawTopInwardOutwardHeader();
            drawMarkaSectionHeader(`${bucket.displayName} (cont.)`, markaBalTag, markaNil);
          }

          if (i % 2 === 1) {
            page.fillRect(MARGIN_X, y, CONTENT_WIDTH, rowH, SURFACE);
          }

          page.line(MARGIN_X, y + rowH, PAGE_WIDTH - MARGIN_X, y + rowH, BORDER, 0.55);
          page.line(MARGIN_X, y, MARGIN_X, y + rowH, BORDER, 0.55);
          page.line(PAGE_WIDTH - MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + rowH, BORDER, 0.55);
          page.line(midX, y, midX, y + rowH, NAVY, 0.9);

          if (inRow) {
            let lx = MARGIN_X + 5;
            page.text(formatShortRegisterDate(inRow.date), lx, y + 12, 8, SLATE);
            lx += inDateW;
            let ly = y + 12;
            for (const line of inRefLines) {
              page.text(line, lx, ly, 8, SLATE);
              ly += 11;
            }
            page.text(formatNumber(inRow.than), midX - 6, y + 12, 8, NAVY, {
              bold: true,
              align: 'right',
            });
          }

          if (outRow) {
            let rx = midX + 6;
            page.text(formatShortRegisterDate(outRow.date), rx, y + 12, 8, SLATE);
            rx += outDateW;
            let ry = y + 12;
            for (const line of outRefLines) {
              page.text(line, rx, ry, 8, SLATE);
              ry += 11;
            }
            page.text(
              formatNumber(outRow.than),
              PAGE_WIDTH - MARGIN_X - outBalW - 6,
              y + 12,
              8,
              GREEN,
              { bold: true, align: 'right' },
            );
            const balVal = runningBalanceByOutwardId.get(outRow.id) ?? 0;
            page.text(
              balVal === 0 ? 'NIL' : formatNumber(balVal),
              PAGE_WIDTH - MARGIN_X - 6,
              y + 12,
              8,
              balVal === 0 ? GREEN : AMBER,
              { bold: true, align: 'right' },
            );
          }

          y += rowH;
        }

        ensureSpace(34);
        page.fillRect(MARGIN_X, y, CONTENT_WIDTH, 20, TRACK);
        page.strokeRect(MARGIN_X, y, CONTENT_WIDTH, 20, NAVY, 0.8);
        page.line(midX, y, midX, y + 20, NAVY, 0.9);
        page.text(
          ellipsize(`TOTAL ${bucket.displayName} INWARD (${groupInward.length})`, 8, halfWidthLeft - 72, true),
          MARGIN_X + 6,
          y + 13,
          8,
          NAVY,
          { bold: true },
        );
        page.text(`${formatNumber(markaInwardTotal)} Than`, midX - 6, y + 13, 8, NAVY, {
          bold: true,
          align: 'right',
        });
        page.text(
          ellipsize(`OUTWARD (${groupOutward.length})`, 8, 95, true),
          midX + 6,
          y + 13,
          8,
          NAVY,
          { bold: true },
        );
        page.text(
          formatNumber(markaOutwardTotal),
          PAGE_WIDTH - MARGIN_X - outBalW - 6,
          y + 13,
          8,
          GREEN,
          { bold: true, align: 'right' },
        );
        page.text(
          markaNil ? 'NIL' : formatNumber(markaBalance),
          PAGE_WIDTH - MARGIN_X - 6,
          y + 13,
          8,
          markaNil ? GREEN : AMBER,
          { bold: true, align: 'right' },
        );
        y += 30;
      });

      ensureSpace(34);
      const totalInwardThan = ledgerEntries
        .filter((e) => e.type === LedgerEntryType.INWARD)
        .reduce((sum, e) => sum + e.than, 0);
      const totalOutwardThan = ledgerEntries
        .filter((e) => e.type === LedgerEntryType.OUTWARD)
        .reduce((sum, e) => sum + e.than, 0);
      const regBal = Math.max(0, totalInwardThan - totalOutwardThan);
      const regNil = totalInwardThan > 0 && regBal === 0;

      page.fillRect(MARGIN_X, y, CONTENT_WIDTH, 24, regNil ? GREEN_SOFT : AMBER_SOFT);
      page.strokeRect(MARGIN_X, y, CONTENT_WIDTH, 24, regNil ? GREEN : AMBER, 0.8);
      page.text(
        regNil
          ? `TOTAL CLOSING BALANCE: NIL (All Markas Settled | ${formatNumber(totalInwardThan)} Than)`
          : `TOTAL CLOSING BALANCE: ${formatNumber(regBal)} Than Pending (In ${formatNumber(totalInwardThan)} | Out ${formatNumber(totalOutwardThan)})`,
        MARGIN_X + 10,
        y + 15.5,
        9.5,
        regNil ? GREEN : AMBER_DARK,
        { bold: true },
      );
      y += 36;
    }
  }

  // 4. Marka / Quality-Wise Stock Breakdown Table
  const qualityLots = client.qualityLots ?? [];
  if (qualityLots.length > 0) {
    ensureSpace(78);
    page.text(
      `MARKA / QUALITY-WISE STOCK BREAKDOWN (${formatNumber(qualityLots.length)})`,
      MARGIN_X,
      y,
      11.5,
      NAVY,
      { bold: true },
    );
    y += 10;

    const qNameW = 190;
    const qSentW = 75;
    const qProcW = 85;
    const qPendW = 78;
    const qStatusW = CONTENT_WIDTH - qNameW - qSentW - qProcW - qPendW;

    const drawQualityHeader = () => {
      page.fillRect(MARGIN_X, y, CONTENT_WIDTH, 22, NAVY);
      let qx = MARGIN_X + 6;
      page.text('MARKA / QUALITY', qx, y + 14, 8.5, WHITE, { bold: true });
      qx += qNameW;
      page.text('INWARD', qx + qSentW - 8, y + 14, 8.5, WHITE, { bold: true, align: 'right' });
      qx += qSentW;
      page.text('OUTWARD', qx + qProcW - 8, y + 14, 8.5, WHITE, { bold: true, align: 'right' });
      qx += qProcW;
      page.text('BALANCE', qx + qPendW - 8, y + 14, 8.5, WHITE, { bold: true, align: 'right' });
      qx += qPendW;
      page.text('STATUS', qx + qStatusW - 6, y + 14, 8.5, WHITE, { bold: true, align: 'right' });
      y += 22;
    };

    drawQualityHeader();
    qualityLots.forEach((q, idx) => {
      const qPending = getLotsPending(q);
      const qStatus = getClientStatus(q);
      const qIsNil = q.lotsSent > 0 && qPending === 0;
      const qStatusText =
        qStatus === ClientStatus.COMPLETED
          ? 'Settled (NIL)'
          : qStatus === ClientStatus.IN_PROGRESS
            ? 'In Progress'
            : 'Not Started';
      const qStatusColor: Rgb =
        qStatus === ClientStatus.COMPLETED
          ? GREEN
          : qStatus === ClientStatus.IN_PROGRESS
            ? AMBER
            : MUTED;

      const nameLines = wrapText(q.qualityName, 8.5, qNameW - 10, true);
      const rowHeight = Math.max(1, nameLines.length) * 12 + 10;
      if (y + rowHeight > PAGE_HEIGHT - BOTTOM_LIMIT) {
        startNextPage();
        drawQualityHeader();
      }
      if (idx % 2 === 1) {
        page.fillRect(MARGIN_X, y, CONTENT_WIDTH, rowHeight, SURFACE);
      }
      page.line(MARGIN_X, y + rowHeight, PAGE_WIDTH - MARGIN_X, y + rowHeight, BORDER, 0.6);

      let ly = y + 14;
      for (const line of nameLines) {
        page.text(line, MARGIN_X + 6, ly, 8.5, SLATE, { bold: true });
        ly += 12;
      }
      let qx = MARGIN_X + qNameW;
      page.text(formatNumber(q.lotsSent), qx + qSentW - 8, y + 14, 8.5, NAVY, {
        bold: true,
        align: 'right',
      });
      qx += qSentW;
      page.text(formatNumber(q.lotsProcessed), qx + qProcW - 8, y + 14, 8.5, GREEN, {
        bold: true,
        align: 'right',
      });
      qx += qProcW;
      page.text(qIsNil ? 'NIL' : formatNumber(qPending), qx + qPendW - 8, y + 14, 8.5, qIsNil ? GREEN : AMBER, {
        bold: true,
        align: 'right',
      });
      qx += qPendW;
      page.text(qStatusText, qx + qStatusW - 6, y + 14, 8, qStatusColor, {
        bold: true,
        align: 'right',
      });
      y += rowHeight;
    });

    // Total Row
    if (y + 24 > PAGE_HEIGHT - BOTTOM_LIMIT) {
      startNextPage();
      drawQualityHeader();
    }
    page.fillRect(MARGIN_X, y, CONTENT_WIDTH, 22, TRACK);
    page.line(MARGIN_X, y + 22, PAGE_WIDTH - MARGIN_X, y + 22, NAVY, 0.8);
    page.text('TOTAL', MARGIN_X + 6, y + 14, 8.5, NAVY, { bold: true });
    let tx = MARGIN_X + qNameW;
    page.text(formatNumber(client.lotsSent), tx + qSentW - 8, y + 14, 8.5, NAVY, {
      bold: true,
      align: 'right',
    });
    tx += qSentW;
    page.text(formatNumber(client.lotsProcessed), tx + qProcW - 8, y + 14, 8.5, GREEN, {
      bold: true,
      align: 'right',
    });
    tx += qProcW;
    page.text(balanceDisplay, tx + qPendW - 8, y + 14, 8.5, balanceColor, {
      bold: true,
      align: 'right',
    });
    tx += qPendW;
    page.text(`${percent}%`, tx + qStatusW - 6, y + 14, 8.5, NAVY, {
      bold: true,
      align: 'right',
    });
    y += 40;
  }

  // 5. Lot Activity & Confirmation Log Table
  ensureSpace(64);
  page.text(`LOT ACTIVITY & CONFIRMATION LOG (${formatNumber(logs.length)})`, MARGIN_X, y, 11.5, NAVY, {
    bold: true,
  });
  y += 10;

  const colDateW = 108;
  const colActionW = 112;
  const colChangeW = 120;
  const colNoteW = CONTENT_WIDTH - colDateW - colActionW - colChangeW;

  const drawTableHeader = () => {
    page.fillRect(MARGIN_X, y, CONTENT_WIDTH, 22, NAVY);
    let cx = MARGIN_X + 6;
    page.text('DATE & TIME', cx, y + 14, 8.5, WHITE, { bold: true });
    cx += colDateW;
    page.text('ACTION', cx, y + 14, 8.5, WHITE, { bold: true });
    cx += colActionW;
    page.text('OLD -> NEW', cx, y + 14, 8.5, WHITE, { bold: true });
    cx += colChangeW;
    page.text('REMARKS / NOTE', cx, y + 14, 8.5, WHITE, { bold: true });
    y += 22;
  };

  if (logs.length === 0) {
    page.fillRect(MARGIN_X, y, CONTENT_WIDTH, 34, SURFACE);
    page.strokeRect(MARGIN_X, y, CONTENT_WIDTH, 34, BORDER, 0.8);
    page.text('No lot activity has been logged for this client yet.', MARGIN_X + 12, y + 21, 9.5, SLATE);
    y += 48;
  } else {
    drawTableHeader();
    logs.forEach((log, index) => {
      const dateLines = wrapText(formatCompactDateTime(log.timestamp), 8.5, colDateW - 10);
      const actionLines = wrapText(formatActionLabel(log.action), 8.5, colActionW - 10);
      const changeLines = wrapText(formatChangeValue(log), 8.5, colChangeW - 10);
      const noteLines = wrapText(log.note?.trim() ? log.note : '-', 8.5, colNoteW - 10);

      const maxLines = Math.max(
        dateLines.length,
        actionLines.length,
        changeLines.length,
        noteLines.length,
      );
      const rowHeight = maxLines * 12 + 12;

      if (y + rowHeight > PAGE_HEIGHT - BOTTOM_LIMIT) {
        startNextPage();
        drawTableHeader();
      }

      if (index % 2 === 1) {
        page.fillRect(MARGIN_X, y, CONTENT_WIDTH, rowHeight, SURFACE);
      }
      page.line(MARGIN_X, y + rowHeight, PAGE_WIDTH - MARGIN_X, y + rowHeight, BORDER, 0.6);

      const drawColumn = (lines: string[], startX: number) => {
        let ly = y + 14;
        for (const line of lines) {
          page.text(line, startX, ly, 8.5, SLATE);
          ly += 12;
        }
      };

      let cx = MARGIN_X + 6;
      drawColumn(dateLines, cx);
      cx += colDateW;
      drawColumn(actionLines, cx);
      cx += colActionW;
      drawColumn(changeLines, cx);
      cx += colChangeW;
      drawColumn(noteLines, cx);

      y += rowHeight;
    });
    y += 22;
  }

  // 5. Client Confirmation & Sign-Off Block
  const signOffHeight = 136;
  ensureSpace(signOffHeight);

  page.fillRect(MARGIN_X, y, CONTENT_WIDTH, signOffHeight, SURFACE);
  page.strokeRect(MARGIN_X, y, CONTENT_WIDTH, signOffHeight, BORDER, 0.8);
  page.text('CLIENT CONFIRMATION & SIGN-OFF', MARGIN_X + 14, y + 22, 11, NAVY, { bold: true });

  const declaration = `I confirm that the above party ledger statement (${formatNumber(client.lotsSent)} Than inward, ${formatNumber(client.lotsProcessed)} Than outward, balance ${balanceDisplay}) for ${client.firmName} has been reviewed and verified.`;
  const declLines = wrapText(declaration, 9.5, CONTENT_WIDTH - 28);
  let dy = y + 38;
  for (const line of declLines) {
    page.text(line, MARGIN_X + 14, dy, 9.5, SLATE);
    dy += 13;
  }

  const sigLineY = y + signOffHeight - 36;
  const halfW = (CONTENT_WIDTH - 52) / 2;
  const leftSigX = MARGIN_X + 14;
  const rightSigX = leftSigX + halfW + 24;

  page.line(leftSigX, sigLineY, leftSigX + halfW, sigLineY, SLATE, 0.8);
  page.text('Authorized Factory Signatory & Date', leftSigX, sigLineY + 14, 8.5, MUTED, { bold: true });

  page.line(rightSigX, sigLineY, rightSigX + halfW, sigLineY, SLATE, 0.8);
  const clientSigLabel = `Client Confirmation (${ellipsize(client.personName, 8.5, Math.max(40, halfW - 115), true)}) & Date`;
  page.text(clientSigLabel, rightSigX, sigLineY + 14, 8.5, MUTED, { bold: true });

  drawFooter(page, pageNumber);
  pages.push(page);

  return assemblePdf14(pages.map((p) => p.toContentStream()));
}

function assemblePdf14(pageStreams: string[]): Uint8Array {
  const encoder = new TextEncoder();
  const chunks: Uint8Array[] = [];
  const offsets: number[] = [0];
  let cursor = 0;

  const push = (str: string) => {
    const bytes = encoder.encode(str);
    chunks.push(bytes);
    cursor += bytes.length;
  };

  push('%PDF-1.4\n%\xE2\xE3\xCF\xD3\n');

  const pageCount = pageStreams.length;
  // Object IDs:
  // 1: Catalog, 2: Pages, 3: Helvetica (/F1), 4: Helvetica-Bold (/F2)
  // 5..(5 + pageCount - 1): Page objects
  // (5 + pageCount)..(5 + 2*pageCount - 1): Content stream objects
  const firstPageId = 5;
  const firstContentId = 5 + pageCount;
  const pageRefs = Array.from({ length: pageCount }, (_, i) => `${firstPageId + i} 0 R`).join(' ');

  const writeObject = (id: number, body: string) => {
    offsets[id] = cursor;
    push(`${id} 0 obj\n${body}\nendobj\n`);
  };

  writeObject(1, '<< /Type /Catalog /Pages 2 0 R >>');
  writeObject(2, `<< /Type /Pages /Kids [ ${pageRefs} ] /Count ${pageCount} >>`);
  writeObject(3, '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>');
  writeObject(4, '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>');

  for (let i = 0; i < pageCount; i += 1) {
    const pageId = firstPageId + i;
    const contentId = firstContentId + i;
    writeObject(
      pageId,
      `<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${PAGE_WIDTH} ${PAGE_HEIGHT}] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents ${contentId} 0 R >>`,
    );
  }

  for (let i = 0; i < pageCount; i += 1) {
    const contentId = firstContentId + i;
    const stream = pageStreams[i];
    const streamLen = encoder.encode(stream).length;
    writeObject(contentId, `<< /Length ${streamLen} >>\nstream\n${stream}\nendstream`);
  }

  const totalObjects = 4 + pageCount * 2;
  const xrefStart = cursor;
  push(`xref\n0 ${totalObjects + 1}\n`);
  push('0000000000 65535 f \n');
  for (let id = 1; id <= totalObjects; id += 1) {
    const padded = String(offsets[id]).padStart(10, '0');
    push(`${padded} 00000 n \n`);
  }
  push(`trailer\n<< /Size ${totalObjects + 1} /Root 1 0 R >>\nstartxref\n${xrefStart}\n%%EOF\n`);

  const totalLength = chunks.reduce((sum, c) => sum + c.length, 0);
  const output = new Uint8Array(totalLength);
  let pos = 0;
  for (const chunk of chunks) {
    output.set(chunk, pos);
    pos += chunk.length;
  }
  return output;
}

export function downloadPdfFile(pdfBytes: Uint8Array, filename: string): void {
  const safeBytes = new Uint8Array(pdfBytes);
  const blob = new Blob([safeBytes], { type: 'application/pdf' });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = filename;
  document.body.appendChild(anchor);
  anchor.click();
  document.body.removeChild(anchor);
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}
