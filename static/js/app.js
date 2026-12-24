/**
 * StudyFlow Main SPA Router & Global Shell Controller
 */
import { api } from './api.js';
import {
  state,
  initTheme,
  toggleTheme,
  getSavedCourseId,
  setCurrentCourseId,
  getCurrentCourse,
  escapeHtml,
  showToast,
} from './store.js';
import { renderHomeView, renderRecordsView } from './home.js';
import { renderQuizView, cleanupQuiz } from './quiz.js';
import { renderReportView, cleanupReport } from './report.js';
import { renderReaderView, cleanupReader } from './reader.js';
import { openCourseSyncModal } from './sync_modal.js';

const appMain = document.getElementById('app-main');

function navigate(hash) {
  if (window.location.hash === hash) {
    handleRoute();
  } else {
    window.location.hash = hash;
  }
}

function parseHashRoute() {
  const raw = (window.location.hash || '#/home').replace(/^#\/?/, '');
  const parts = raw.split('/').filter(Boolean).map((p) => decodeURIComponent(p));
  const head = parts[0] || 'home';
  return { head, parts };
}

function updateActiveNav(head) {
  const activeRoute = ['home', 'reader', 'records'].includes(head) ? head : '';
  document.querySelectorAll('.nav-tab, .mobile-nav-item').forEach((el) => {
    el.classList.toggle('is-active', el.dataset.route === activeRoute);
  });
}

function updateTopbarCoursePill() {
  const course = getCurrentCourse();
  const label = document.getElementById('course-pill-label');
  const dot = document.getElementById('course-pill-dot');
  if (label) {
    label.textContent = course ? (course.short_name || course.name) : '无课程';
  }
  if (dot && course?.accent_color) {
    dot.style.backgroundColor = course.accent_color;
  }
}

async function handleRoute() {
  cleanupQuiz();
  cleanupReport();
  cleanupReader();

  const { head, parts } = parseHashRoute();
  updateActiveNav(head);

  if (head === 'quiz' && parts[1]) {
    await renderQuizView(appMain, parts[1], navigate);
  } else if (head === 'report' && parts[1]) {
    await renderReportView(appMain, parts[1], navigate);
  } else if (head === 'reader') {
    await renderReaderView(appMain, parts[1] || '', parts[2] || '', navigate);
  } else if (head === 'records') {
    await renderRecordsView(appMain, navigate);
  } else {
    await renderHomeView(appMain, navigate);
  }
}

function openCourseSwitcherModal() {
  const backdrop = document.getElementById('modal-backdrop');
  if (!backdrop) return;
  const currentId = getCurrentCourse()?.id;

  const listHtml = state.courses.length > 0
    ? state.courses.map((c) => {
        const active = c.id === currentId;
        const acc = c.attempted_count > 0 ? `${Math.round(c.accuracy_rate || 0)}% 正确率` : '尚未作答';
        return `
          <button type="button" class="material-card" style="padding:12px 14px;border-color:${active ? 'var(--accent)' : 'var(--border-hairline)'};background:${active ? 'var(--accent-soft)' : 'var(--bg-surface)'}" data-pick-course="${escapeHtml(c.id)}">
            <div class="row-between" style="width:100%">
              <div class="row-wrap" style="gap:8px">
                <span style="width:10px;height:10px;border-radius:50%;background:${escapeHtml(c.accent_color || '#2563EB')};display:inline-block"></span>
                <strong style="font-size:0.96rem">${escapeHtml(c.name)}</strong>
              </div>
              ${active ? '<span class="badge badge-accent">当前</span>' : ''}
            </div>
            <div class="text-sm text-secondary">
              ${c.question_count ?? 0} 题 · ${c.material_count ?? 0} 篇资料 · ${acc}
            </div>
          </button>
        `;
      }).join('')
    : '<p class="text-muted">暂无课程数据</p>';

  backdrop.innerHTML = `
    <div class="modal-panel" role="dialog" aria-modal="true" aria-label="切换课程">
      <div class="modal-header">
        <h3 class="modal-title">切换学习课程</h3>
        <button type="button" class="icon-btn" id="modal-close-btn" aria-label="关闭">✕</button>
      </div>
      <div class="modal-body stack-sm">
        ${listHtml}
      </div>
    </div>
  `;
  backdrop.hidden = false;

  const close = () => {
    backdrop.hidden = true;
    backdrop.innerHTML = '';
  };

  backdrop.querySelector('#modal-close-btn')?.addEventListener('click', close);
  backdrop.addEventListener('click', (e) => {
    if (e.target === backdrop) close();
  }, { once: true });

  backdrop.querySelectorAll('[data-pick-course]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const nextId = btn.dataset.pickCourse;
      close();
      if (nextId !== currentId) {
        setCurrentCourseId(nextId);
        updateTopbarCoursePill();
        const { head } = parseHashRoute();
        if (head === 'quiz' || head === 'report') {
          navigate('#/home');
        } else {
          handleRoute();
        }
      }
    });
  });
}

async function openLanQrModal() {
  const backdrop = document.getElementById('modal-backdrop');
  if (!backdrop) return;

  backdrop.innerHTML = `
    <div class="modal-panel" role="dialog" aria-modal="true" aria-label="局域网扫码访问">
      <div class="modal-header">
        <h3 class="modal-title">手机扫码 · 局域网访问</h3>
        <button type="button" class="icon-btn" id="modal-close-btn" aria-label="关闭">✕</button>
      </div>
      <div class="modal-body">
        <div class="loading-state" style="padding:28px 10px">
          <div class="spinner"></div>
          <p>正在获取局域网地址与二维码...</p>
        </div>
      </div>
    </div>
  `;
  backdrop.hidden = false;

  const close = () => {
    backdrop.hidden = true;
    backdrop.innerHTML = '';
  };
  backdrop.querySelector('#modal-close-btn')?.addEventListener('click', close);
  backdrop.addEventListener('click', (e) => {
    if (e.target === backdrop) close();
  }, { once: true });

  try {
    const info = await api.getSystemInfo();
    state.systemInfo = info;
    const body = backdrop.querySelector('.modal-body');
    if (!body) return;

    body.innerHTML = `
      <div class="stack-md">
        ${info.qr_svg ? `<div class="qr-svg-wrap">${info.qr_svg}</div>` : ''}
        <div class="stack-sm">
          <div class="text-sm text-secondary">局域网访问地址（同一 Wi-Fi 下手机扫码直连）：</div>
          <div class="row-between card card-compact" style="background:var(--bg-subtle)">
            <code class="mono text-sm" style="word-break:break-all">${escapeHtml(info.lan_url || info.local_url || '')}</code>
            <button type="button" class="btn btn-secondary btn-sm" id="btn-copy-lan">复制</button>
          </div>
          <div class="text-sm text-muted">
            当前已加载 ${info.course_count ?? 0} 门课程 · 共 ${info.total_questions ?? 0} 道题目
          </div>
        </div>
      </div>
    `;

    body.querySelector('#btn-copy-lan')?.addEventListener('click', async () => {
      const url = info.lan_url || info.local_url || '';
      try {
        await navigator.clipboard.writeText(url);
        showToast('已复制局域网访问地址', 'success');
      } catch {
        showToast('复制失败，请手动长按复制');
      }
    });
  } catch (err) {
    const body = backdrop.querySelector('.modal-body');
    if (body) {
      body.innerHTML = `<div class="empty-state"><p>${escapeHtml(err.message || '获取系统信息失败')}</p></div>`;
    }
  }
}

async function handleReloadSystem() {
  const btn = document.getElementById('btn-reload');
  if (!btn || btn.classList.contains('is-spinning')) return;
  btn.classList.add('is-spinning');

  try {
    const res = await api.reloadSystem();
    const coursesRes = await api.getCourses();
    state.courses = coursesRes?.courses || [];
    state.knowledgeTermsByCourse.clear();

    const savedId = getSavedCourseId();
    const matched = state.courses.find((c) => c.id === savedId) || state.courses[0];
    setCurrentCourseId(matched ? matched.id : null);
    updateTopbarCoursePill();

    showToast(`热重载完成：${res.courses_loaded ?? state.courses.length} 门课程 · ${res.total_questions ?? 0} 题`, 'success');
    const { head } = parseHashRoute();
    if (head !== 'quiz') {
      await handleRoute();
    }
  } catch (err) {
    showToast(err.message || '热重载失败', 'error');
  } finally {
    btn.classList.remove('is-spinning');
  }
}

async function bootstrap() {
  initTheme();

  document.getElementById('btn-theme-toggle')?.addEventListener('click', toggleTheme);
  document.getElementById('btn-course-switcher')?.addEventListener('click', openCourseSwitcherModal);
  document.getElementById('btn-lan-qr')?.addEventListener('click', openLanQrModal);
  document.getElementById('btn-course-sync')?.addEventListener('click', () => {
    openCourseSyncModal({
      onSynced: async () => {
        const coursesRes = await api.getCourses();
        state.courses = coursesRes?.courses || [];
        state.knowledgeTermsByCourse.clear();

        const savedId = getSavedCourseId();
        const matched = state.courses.find((c) => c.id === savedId) || state.courses[0] || null;
        setCurrentCourseId(matched ? matched.id : null);
        updateTopbarCoursePill();

        const { head } = parseHashRoute();
        if (head !== 'quiz') {
          await handleRoute();
        }
      },
    });
  });
  document.getElementById('btn-reload')?.addEventListener('click', handleReloadSystem);

  try {
    const coursesRes = await api.getCourses();
    state.courses = coursesRes?.courses || [];
    const savedId = getSavedCourseId();
    const initialCourse = state.courses.find((c) => c.id === savedId) || state.courses[0] || null;
    if (initialCourse) {
      setCurrentCourseId(initialCourse.id);
    }
    updateTopbarCoursePill();
  } catch (err) {
    showToast(err.message || '初始化课程列表失败', 'error');
  }

  window.addEventListener('hashchange', handleRoute);
  if (!window.location.hash) {
    window.location.replace('#/home');
  } else {
    await handleRoute();
  }
}

bootstrap();
