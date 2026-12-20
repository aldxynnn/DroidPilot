export type InspectorLanguage = 'id' | 'en';

export interface InspectorStrings {
  language: InspectorLanguage;
  appSubtitle: string;
  modeLive: string;
  modeSample: string;
  statusSample: string;
  statusConnected: (port: string) => string;
  statusConnecting: string;
  statusError: string;
  statusDisconnected: string;
  themeToLight: string;
  themeToDark: string;
  themeLightLabel: string;
  themeDarkLabel: string;
  langToggleTitle: string;
  dismissNotice: string;
  sampleBannerText: string;
  sampleBannerAction: string;
  // Live Bridge Bar
  bridgeTitle: string;
  bridgeSubtitle: string;
  copyCommand: string;
  copied: string;
  portLabel: string;
  tokenLabel: string;
  tokenPlaceholder: string;
  showToken: string;
  hideToken: string;
  connectBridge: string;
  connecting: string;
  disconnect: string;
  ping: string;
  snapshot: string;
  clearTrace: string;
  exportJson: string;
  importJson: string;
  retry: string;
  // Unified Live Empty Card
  liveSetupTitle: string;
  liveSetupSubtitle: string;
  step1Title: string;
  step1Desc: string;
  step2Title: string;
  step2Desc: (port: string) => string;
  step3Title: string;
  step3Desc: string;
  openSampleButton: string;
  liveConnectedTitle: (device: string) => string;
  liveConnectedDesc: string;
  takeSnapshotCta: string;
  testPingCta: string;
  // Errors & notices
  errNotConnected: string;
  errImportInvalid: string;
  noticeImported: (count: number) => string;
  noticeExported: (count: number) => string;
  noticeCopiedNode: (id: number) => string;
  // Trace list
  stepTraceTitle: string;
  stepsCount: (count: number) => string;
  noGoalYet: string;
  metricState: string;
  metricLocal: string;
  metricHealed: string;
  metricVision: string;
  emptyStepsShort: string;
  navHint: string;
  prevStep: string;
  nextStep: string;
  sourceLocal: string;
  sourceAiPlan: string;
  sourceHealed: string;
  sourceVision: string;
  sourceSafety: string;
  // Step detail
  safetyTitle: string;
  safetyMatchedPrefix: string;
  safetyTargetPrefix: string;
  safetyNote: string;
  agentErrorTitle: string;
  stepLabel: (num: number) => string;
  detailTarget: string;
  detailHashTransition: string;
  detailThought: string;
  detailNodePrefix: string;
  idleDetailConnectedTitle: string;
  idleDetailConnectedBody: string;
  // Vision SoM
  visionTitle: string;
  visionMeta: (pkg: string, w: number, h: number, count: number) => string;
  visionBadge: string;
  visionMarkersHeading: string;
  // UI Tree
  treeTitle: string;
  treeMeta: (pkg: string, hash: string, count: number) => string;
  treePlaceholder: string;
  treeSearchPlaceholder: string;
  filterAll: string;
  filterClickable: string;
  filterEditable: string;
  filterScrollable: string;
  treeEmptyStep: string;
  treeZeroNodes: (pkg: string) => string;
  treeNoMatch: string;
  colId: string;
  colRole: string;
  colLabel: string;
  colFlags: string;
  colBounds: string;
  rowCopyHint: string;
  statusMap: Record<string, string>;
}

export const ID_STRINGS: InspectorStrings = {
  language: 'id',
  appSubtitle: 'Inspector',
  modeLive: 'Live ADB',
  modeSample: 'Sample Trace',
  statusSample: 'Sample · Read-only',
  statusConnected: (port) => `127.0.0.1:${port}`,
  statusConnecting: 'Menghubungkan...',
  statusError: 'Gagal connect',
  statusDisconnected: 'Terputus',
  themeToLight: 'Ganti ke mode terang',
  themeToDark: 'Ganti ke mode gelap',
  themeLightLabel: 'Terang',
  themeDarkLabel: 'Gelap',
  langToggleTitle: 'Switch to English',
  dismissNotice: 'Tutup notifikasi',
  sampleBannerText: 'Menampilkan contoh rekaman (Sample Trace). Data ini hanya untuk referensi UI.',
  sampleBannerAction: 'Pakai Live ADB',
  bridgeTitle: 'Debug Bridge (Loopback)',
  bridgeSubtitle: 'Koneksi lokal 127.0.0.1 (read-only) untuk PING & GET_UI_SNAPSHOT.',
  copyCommand: 'Salin',
  copied: 'Tersalin',
  portLabel: 'Port',
  tokenLabel: 'Session Token (Pengaturan Android → Debug Bridge)',
  tokenPlaceholder: 'Paste 32-char token dari perangkat',
  showToken: 'Tampilkan token',
  hideToken: 'Sembunyikan token',
  connectBridge: 'Hubungkan',
  connecting: 'Menghubungkan...',
  disconnect: 'Putuskan',
  ping: 'Ping',
  snapshot: 'Snapshot UI',
  clearTrace: 'Hapus trace',
  exportJson: 'Export JSON',
  importJson: 'Import JSON',
  retry: 'Coba lagi',
  liveSetupTitle: 'Hubungkan perangkat Android',
  liveSetupSubtitle: 'Ikuti 3 langkah singkat ini untuk memantau Step Trace dan UI Tree secara langsung.',
  step1Title: 'Aktifkan Debug Bridge',
  step1Desc: 'Buka DroidPilot di Android → Pengaturan → Debug Bridge, lalu aktifkan switch.',
  step2Title: 'Forward port via ADB',
  step2Desc: (port) => `Jalankan adb forward tcp:${port} tcp:${port} di terminal.`,
  step3Title: 'Masukkan Session Token',
  step3Desc: 'Copy token dari halaman Debug Bridge, paste di toolbar atas, lalu klik Hubungkan.',
  openSampleButton: 'Lihat Sample Trace',
  liveConnectedTitle: (device) => `Terhubung ke ${device}`,
  liveConnectedDesc: 'Jalankan tugas di Android untuk melihat Step Trace masuk otomatis, atau ambil Snapshot UI layar aktif sekarang.',
  takeSnapshotCta: 'Ambil Snapshot UI',
  testPingCta: 'Test Ping',
  errNotConnected: 'Belum terhubung ke Debug Bridge Android.',
  errImportInvalid: 'Format file JSON trace tidak valid.',
  noticeImported: (count) => `Berhasil memuat ${count} step dari file JSON.`,
  noticeExported: (count) => `Export ${count} step ke file JSON selesai.`,
  noticeCopiedNode: (id) => `Selector node [${id}] disalin ke clipboard.`,
  stepTraceTitle: 'Step Trace',
  stepsCount: (count) => `${count} step`,
  noGoalYet: 'Belum ada task aktif.',
  metricState: 'Status',
  metricLocal: 'Local',
  metricHealed: 'Healed',
  metricVision: 'Vision',
  emptyStepsShort: 'Belum ada step terekam. Jalankan tugas di Android untuk mulai merekam.',
  navHint: '↑ / ↓ navigasi',
  prevStep: 'Prev',
  nextStep: 'Next',
  sourceLocal: 'LOCAL',
  sourceAiPlan: 'AI PLAN',
  sourceHealed: 'HEALED',
  sourceVision: 'VISION SoM',
  sourceSafety: 'SAFETY',
  safetyTitle: 'Konfirmasi SafetyGuard',
  safetyMatchedPrefix: 'keyword',
  safetyTargetPrefix: 'Target',
  safetyNote: 'Approval jarak jauh dimatikan — konfirmasi langsung dari perangkat Android.',
  agentErrorTitle: 'Error dari Android',
  stepLabel: (num) => `STEP #${num}`,
  detailTarget: 'Target',
  detailHashTransition: 'Screen Hash',
  detailThought: 'Reasoning',
  detailNodePrefix: 'node',
  idleDetailConnectedTitle: 'Siap inspeksi',
  idleDetailConnectedBody: 'Pilih salah satu step di kiri atau tekan Snapshot UI untuk membaca layar aktif.',
  visionTitle: 'Vision Fallback (Set-of-Mark)',
  visionMeta: (pkg, w, h, count) => `${pkg} · ${w}×${h} · ${count} marker`,
  visionBadge: 'API 30+ Screenshot',
  visionMarkersHeading: 'Marker Terdeteksi',
  treeTitle: 'UI Tree',
  treeMeta: (pkg, hash, count) => `${pkg} · ${hash} · ${count}/60 node`,
  treePlaceholder: 'Snapshot AccessibilityNodeInfo (maks 60 node)',
  treeSearchPlaceholder: 'Cari text, desc, role, atau resourceId...',
  filterAll: 'Semua',
  filterClickable: 'Click',
  filterEditable: 'Edit',
  filterScrollable: 'Scroll',
  treeEmptyStep: 'Belum ada snapshot UI Tree untuk step ini.',
  treeZeroNodes: (pkg) =>
    `0 node dikembalikan untuk ${pkg}. Layar WebView/Canvas otomatis beralih ke Vision Fallback (Set-of-Mark).`,
  treeNoMatch: 'Tidak ada node yang cocok dengan filter.',
  colId: 'ID',
  colRole: 'Role',
  colLabel: 'Text / Desc / Resource',
  colFlags: 'Flags',
  colBounds: 'Bounds',
  rowCopyHint: 'Klik baris untuk copy selector',
  statusMap: {
    IDLE: 'IDLE',
    RUNNING: 'RUNNING',
    PAUSED: 'PAUSED',
    WAITING_CONFIRMATION: 'KONFIRMASI',
    COMPLETED: 'SELESAI',
    FAILED: 'GAGAL',
    CANCELLED: 'STOP',
    BLOCKED_BY_SAFETY: 'DIBLOKIR',
  },
};

export const EN_STRINGS: InspectorStrings = {
  language: 'en',
  appSubtitle: 'Inspector',
  modeLive: 'Live ADB',
  modeSample: 'Sample Trace',
  statusSample: 'Sample · Read-only',
  statusConnected: (port) => `127.0.0.1:${port}`,
  statusConnecting: 'Connecting...',
  statusError: 'Error',
  statusDisconnected: 'Disconnected',
  themeToLight: 'Switch to light mode',
  themeToDark: 'Switch to dark mode',
  themeLightLabel: 'Light',
  themeDarkLabel: 'Dark',
  langToggleTitle: 'Ganti ke Bahasa Indonesia',
  dismissNotice: 'Dismiss notice',
  sampleBannerText: 'Viewing a recorded Sample Trace for reference only.',
  sampleBannerAction: 'Use Live ADB',
  bridgeTitle: 'Debug Bridge (Loopback)',
  bridgeSubtitle: 'Local 127.0.0.1 read-only socket for PING & GET_UI_SNAPSHOT.',
  copyCommand: 'Copy',
  copied: 'Copied',
  portLabel: 'Port',
  tokenLabel: 'Session Token (Android Settings → Debug Bridge)',
  tokenPlaceholder: 'Paste 32-char token from device',
  showToken: 'Show token',
  hideToken: 'Hide token',
  connectBridge: 'Connect',
  connecting: 'Connecting...',
  disconnect: 'Disconnect',
  ping: 'Ping',
  snapshot: 'Snapshot UI',
  clearTrace: 'Clear trace',
  exportJson: 'Export JSON',
  importJson: 'Import JSON',
  retry: 'Retry',
  liveSetupTitle: 'Connect your Android device',
  liveSetupSubtitle: 'Follow these 3 quick steps to inspect Step Trace and UI Tree live.',
  step1Title: 'Enable Debug Bridge',
  step1Desc: 'Open DroidPilot on Android → Settings → Debug Bridge and turn it on.',
  step2Title: 'Forward port via ADB',
  step2Desc: (port) => `Run adb forward tcp:${port} tcp:${port} in your terminal.`,
  step3Title: 'Paste Session Token',
  step3Desc: 'Copy the token from Debug Bridge settings, paste above, and click Connect.',
  openSampleButton: 'View Sample Trace',
  liveConnectedTitle: (device) => `Connected to ${device}`,
  liveConnectedDesc: 'Start a task on Android to stream live steps automatically, or capture the current screen snapshot now.',
  takeSnapshotCta: 'Capture UI Snapshot',
  testPingCta: 'Test Ping',
  errNotConnected: 'Not connected to Android Debug Bridge.',
  errImportInvalid: 'Invalid trace JSON file.',
  noticeImported: (count) => `Loaded ${count} steps from JSON.`,
  noticeExported: (count) => `Exported ${count} steps to JSON.`,
  noticeCopiedNode: (id) => `Copied selector for node [${id}].`,
  stepTraceTitle: 'Step Trace',
  stepsCount: (count) => `${count} ${count === 1 ? 'step' : 'steps'}`,
  noGoalYet: 'No active task yet.',
  metricState: 'State',
  metricLocal: 'Local',
  metricHealed: 'Healed',
  metricVision: 'Vision',
  emptyStepsShort: 'No steps recorded yet. Start a task on Android to stream steps.',
  navHint: '↑ / ↓ navigate',
  prevStep: 'Prev',
  nextStep: 'Next',
  sourceLocal: 'LOCAL',
  sourceAiPlan: 'AI PLAN',
  sourceHealed: 'HEALED',
  sourceVision: 'VISION SoM',
  sourceSafety: 'SAFETY',
  safetyTitle: 'SafetyGuard Confirmation',
  safetyMatchedPrefix: 'keyword',
  safetyTargetPrefix: 'Target',
  safetyNote: 'Remote approval is disabled — confirm directly on the Android device.',
  agentErrorTitle: 'Android task error',
  stepLabel: (num) => `STEP #${num}`,
  detailTarget: 'Target',
  detailHashTransition: 'Screen Hash',
  detailThought: 'Reasoning',
  detailNodePrefix: 'node',
  idleDetailConnectedTitle: 'Ready to inspect',
  idleDetailConnectedBody: 'Pick a step on the left or click Snapshot UI to capture the active screen.',
  visionTitle: 'Vision Fallback (Set-of-Mark)',
  visionMeta: (pkg, w, h, count) => `${pkg} · ${w}×${h} · ${count} markers`,
  visionBadge: 'API 30+ Screenshot',
  visionMarkersHeading: 'Detected Markers',
  treeTitle: 'UI Tree',
  treeMeta: (pkg, hash, count) => `${pkg} · ${hash} · ${count}/60 nodes`,
  treePlaceholder: 'AccessibilityNodeInfo snapshot (max 60 nodes)',
  treeSearchPlaceholder: 'Search text, desc, role, or resourceId...',
  filterAll: 'All',
  filterClickable: 'Click',
  filterEditable: 'Edit',
  filterScrollable: 'Scroll',
  treeEmptyStep: 'No UI Tree snapshot attached to this step yet.',
  treeZeroNodes: (pkg) =>
    `0 nodes returned for ${pkg}. Opaque WebView/Canvas screens trigger Vision Fallback (Set-of-Mark) automatically.`,
  treeNoMatch: 'No nodes match the current filter.',
  colId: 'ID',
  colRole: 'Role',
  colLabel: 'Text / Desc / Resource',
  colFlags: 'Flags',
  colBounds: 'Bounds',
  rowCopyHint: 'Click row to copy selector',
  statusMap: {
    IDLE: 'IDLE',
    RUNNING: 'RUNNING',
    PAUSED: 'PAUSED',
    WAITING_CONFIRMATION: 'CONFIRM',
    COMPLETED: 'DONE',
    FAILED: 'FAILED',
    CANCELLED: 'STOPPED',
    BLOCKED_BY_SAFETY: 'BLOCKED',
  },
};

export function getStrings(lang: InspectorLanguage): InspectorStrings {
  return lang === 'en' ? EN_STRINGS : ID_STRINGS;
}
