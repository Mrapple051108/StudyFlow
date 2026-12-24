/**
 * StudyFlow Global State & LocalStorage Persistence
 */

const KEYS = {
  THEME: 'studyflow_theme',
  COURSE_ID: 'studyflow_course_id',
  ACTIVE_SESSION_PREFIX: 'studyflow_active_session_',
  CONFIRM_SINGLE: 'studyflow_confirm_single_choice',
  SHUFFLE_OPTIONS: 'studyflow_shuffle_options',
  READER_FONT: 'studyflow_reader_font',
};

export const TYPE_LABELS = {
  single_choice: '单选题',
  multiple_choice: '多选题',
  short_answer: '简答题',
  calculation: '计算题',
  coding: '编程 / PV题',
};

export const STRATEGY_OPTIONS = [
  { value: 'random', label: '全部随机' },
  { value: 'unseen_first', label: '优先未做' },
  { value: 'mistakes_only', label: '仅刷错题' },
  { value: 'weak_first', label: '薄弱优先' },
];

export const state = {
  theme: 'light',
  courses: [],
  currentCourseId: null,
  courseSummary: null,
  knowledgeTermsByCourse: new Map(),
  systemInfo: null,
  activeQuizSession: null,
};

const listeners = new Set();

export function subscribe(fn) {
  listeners.add(fn);
  return () => listeners.delete(fn);
}

export function notify(event = 'change') {
  listeners.forEach((fn) => {
    try {
      fn(state, event);
    } catch (e) {
      console.error('Store listener error:', e);
    }
  });
}

export function initTheme() {
  let theme = localStorage.getItem(KEYS.THEME);
  if (theme !== 'light' && theme !== 'dark') {
    theme = window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  }
  applyTheme(theme);
  return theme;
}

export function applyTheme(theme) {
  state.theme = theme === 'dark' ? 'dark' : 'light';
  document.documentElement.setAttribute('data-theme', state.theme);
  localStorage.setItem(KEYS.THEME, state.theme);

  const meta = document.getElementById('meta-theme-color');
  if (meta) {
    meta.setAttribute('content', state.theme === 'dark' ? '#0F1117' : '#F7F8FA');
  }

  const lightLink = document.getElementById('hljs-theme-light');
  const darkLink = document.getElementById('hljs-theme-dark');
  if (lightLink && darkLink) {
    lightLink.disabled = state.theme === 'dark';
    darkLink.disabled = state.theme !== 'dark';
  }
  notify('theme');
}

export function toggleTheme() {
  applyTheme(state.theme === 'dark' ? 'light' : 'dark');
}

export function applyCourseAccent(color) {
  const safeColor = /^#[0-9a-fA-F]{3,8}$/.test(color || '') ? color : '#2563EB';
  document.documentElement.style.setProperty('--accent', safeColor);
}

export function getSavedCourseId() {
  return localStorage.getItem(KEYS.COURSE_ID);
}

export function setCurrentCourseId(courseId) {
  state.currentCourseId = courseId;
  if (courseId) {
    localStorage.setItem(KEYS.COURSE_ID, courseId);
    const course = state.courses.find((c) => c.id === courseId);
    if (course) {
      applyCourseAccent(course.accent_color);
    }
  }
  notify('course');
}

export function getCurrentCourse() {
  return state.courses.find((c) => c.id === state.currentCourseId) || state.courses[0] || null;
}

export function getActiveSessionId(courseId) {
  if (!courseId) return null;
  return localStorage.getItem(`${KEYS.ACTIVE_SESSION_PREFIX}${courseId}`) || null;
}

export function setActiveSessionId(courseId, sessionId) {
  if (!courseId) return;
  const key = `${KEYS.ACTIVE_SESSION_PREFIX}${courseId}`;
  if (sessionId) {
    localStorage.setItem(key, sessionId);
  } else {
    localStorage.removeItem(key);
  }
}

export function getConfirmSingleChoice() {
  return localStorage.getItem(KEYS.CONFIRM_SINGLE) === 'true';
}

export function setConfirmSingleChoice(val) {
  localStorage.setItem(KEYS.CONFIRM_SINGLE, val ? 'true' : 'false');
}

export function getShuffleOptions() {
  const val = localStorage.getItem(KEYS.SHUFFLE_OPTIONS);
  return val === null ? true : val === 'true';
}

export function setShuffleOptions(val) {
  localStorage.setItem(KEYS.SHUFFLE_OPTIONS, val ? 'true' : 'false');
}

export function getReaderFontSize() {
  const val = localStorage.getItem(KEYS.READER_FONT);
  return val === 'sm' || val === 'lg' ? val : 'md';
}

export function setReaderFontSize(size) {
  if (size === 'sm' || size === 'md' || size === 'lg') {
    localStorage.setItem(KEYS.READER_FONT, size);
  }
}

export function buildKnowledgeUrl(courseId, kpName, kpHash = '') {
  const params = new URLSearchParams();
  if (courseId) params.set('course', courseId);
  if (kpName) params.set('kp', kpName);
  if (kpHash) params.set('kp_hash', kpHash);
  return `/knowledge.html?${params.toString()}`;
}

export function escapeHtml(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

export function formatDuration(seconds) {
  const total = Math.max(0, Math.round(Number(seconds) || 0));
  const mins = Math.floor(total / 60);
  const secs = total % 60;
  if (mins >= 60) {
    const hrs = Math.floor(mins / 60);
    const remMins = mins % 60;
    return `${hrs}h ${String(remMins).padStart(2, '0')}m`;
  }
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

export function showToast(message, type = 'info', duration = 2600) {
  const container = document.getElementById('toast-container');
  if (!container) return;
  const el = document.createElement('div');
  el.className = `toast ${type === 'error' ? 'is-error' : type === 'success' ? 'is-success' : ''}`;
  el.textContent = message;
  container.appendChild(el);
  setTimeout(() => {
    el.style.opacity = '0';
    el.style.transition = 'opacity 180ms ease';
    setTimeout(() => el.remove(), 200);
  }, duration);
}
