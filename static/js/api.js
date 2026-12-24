/**
 * StudyFlow API Client — Exact FastAPI Backend Contract
 */

export class ApiError extends Error {
  constructor(message, status = 0, detail = null) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.detail = detail;
  }
}

async function request(path, options = {}) {
  const headers = {
    'Accept': 'application/json',
    ...(options.body ? { 'Content-Type': 'application/json' } : {}),
    ...(options.headers || {}),
  };

  let res;
  try {
    res = await fetch(path, {
      ...options,
      headers,
    });
  } catch (err) {
    throw new ApiError('无法连接到服务器，请检查网络或服务状态', 0, err);
  }

  let data = null;
  const contentType = res.headers.get('content-type') || '';
  if (contentType.includes('application/json')) {
    try {
      data = await res.json();
    } catch {
      data = null;
    }
  } else {
    const text = await res.text();
    data = text ? { detail: text } : null;
  }

  if (!res.ok) {
    const msg =
      (data && (data.detail || data.message)) ||
      `请求失败 (HTTP ${res.status})`;
    throw new ApiError(typeof msg === 'string' ? msg : JSON.stringify(msg), res.status, data);
  }

  return data;
}

export const api = {
  // 1. System
  getSystemInfo() {
    return request('/api/system/info');
  },

  reloadSystem() {
    return request('/api/system/reload', { method: 'POST' });
  },

  // 2. Courses
  getCourses() {
    return request('/api/courses');
  },

  getCourseSummary(courseId) {
    return request(`/api/courses/${encodeURIComponent(courseId)}/summary`);
  },

  // 3. Materials & Reading Progress
  getMaterials(courseId) {
    return request(`/api/courses/${encodeURIComponent(courseId)}/materials`);
  },

  getMaterialDetail(courseId, docHash) {
    return request(`/api/courses/${encodeURIComponent(courseId)}/materials/${encodeURIComponent(docHash)}`);
  },

  saveReadingProgress(courseId, docHash, payload) {
    return request(`/api/courses/${encodeURIComponent(courseId)}/materials/${encodeURIComponent(docHash)}/progress`, {
      method: 'PUT',
      body: JSON.stringify(payload),
    });
  },

  // 4. Knowledge Terms & Search
  getKnowledgeTerms(courseId) {
    return request(`/api/courses/${encodeURIComponent(courseId)}/knowledge/terms`);
  },

  searchKnowledge(courseId, query, kpHash = '') {
    const params = new URLSearchParams();
    if (query) params.set('q', query);
    if (kpHash) params.set('kp_hash', kpHash);
    return request(`/api/courses/${encodeURIComponent(courseId)}/knowledge/search?${params.toString()}`);
  },

  // 5. Quiz Sessions
  createQuizSession(payload) {
    return request('/api/quiz/sessions', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  getQuizSession(sessionId) {
    return request(`/api/quiz/sessions/${encodeURIComponent(sessionId)}`);
  },

  revealQuestion(sessionId, qHash) {
    return request(`/api/quiz/sessions/${encodeURIComponent(sessionId)}/reveal/${encodeURIComponent(qHash)}`, {
      method: 'POST',
    });
  },

  submitAnswer(sessionId, payload) {
    return request(`/api/quiz/sessions/${encodeURIComponent(sessionId)}/answer`, {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  finishQuizSession(sessionId) {
    return request(`/api/quiz/sessions/${encodeURIComponent(sessionId)}/finish`, {
      method: 'POST',
    });
  },

  getQuizReport(sessionId) {
    return request(`/api/quiz/sessions/${encodeURIComponent(sessionId)}/report`);
  },

  // 6. Mistakes, Flags & History
  getMistakes(courseId) {
    return request(`/api/courses/${encodeURIComponent(courseId)}/mistakes`);
  },

  updateQuestionFlags(courseId, payload) {
    return request(`/api/courses/${encodeURIComponent(courseId)}/question-flags`, {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },

  getHistory(courseId) {
    return request(`/api/courses/${encodeURIComponent(courseId)}/history`);
  },

  // 7. Activity Overview & Settings
  getActivityOverview(year = null) {
    const query = year !== null && year !== undefined && year !== ''
      ? `?year=${encodeURIComponent(year)}`
      : '';
    return request(`/api/stats/overview${query}`);
  },

  setDailyGoal(dailyGoal) {
    return request('/api/settings/daily-goal', {
      method: 'PUT',
      body: JSON.stringify({ daily_goal: Number(dailyGoal) }),
    });
  },

  refreshAchievements(scope) {
    return request('/api/achievements/refresh', {
      method: 'POST',
      body: JSON.stringify({ scope }),
    });
  },

  // 8. Course Repository Sync
  getSyncConfig() {
    return request('/api/sync/config');
  },

  updateSyncConfig(payload) {
    return request('/api/sync/config', {
      method: 'PUT',
      body: JSON.stringify(payload),
    });
  },

  getSyncLocal() {
    return request('/api/sync/local');
  },

  checkRemoteSync() {
    return request('/api/sync/check', { method: 'POST' });
  },

  applyCourseSync(payload) {
    return request('/api/sync/apply', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  },
};
