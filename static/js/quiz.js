/**
 * StudyFlow Single-Question Quiz View (#/quiz/:sessionId)
 */
import { api } from './api.js';
import {
  state,
  TYPE_LABELS,
  applyCourseAccent,
  getConfirmSingleChoice,
  setActiveSessionId,
  buildKnowledgeUrl,
  escapeHtml,
  formatDuration,
  showToast,
} from './store.js';
import {
  renderMarkdownToElement,
  highlightKnowledgeInContainer,
} from './markdown.js';

let activeCleanup = null;

export function cleanupQuiz() {
  document.body.classList.remove('is-quiz-mode');
  if (typeof activeCleanup === 'function') {
    activeCleanup();
    activeCleanup = null;
  }
}

export async function renderQuizView(containerEl, sessionId, navigate) {
  cleanupQuiz();
  document.body.classList.add('is-quiz-mode');

  containerEl.innerHTML = `
    <div class="container-narrow">
      <div class="loading-state">
        <div class="spinner"></div>
        <p>正在加载练习会话...</p>
      </div>
    </div>
  `;

  let session;
  try {
    session = await api.getQuizSession(sessionId);
  } catch (err) {
    document.body.classList.remove('is-quiz-mode');
    containerEl.innerHTML = `
      <div class="container-narrow">
        <div class="card empty-state">
          <p>${escapeHtml(err.message || '练习会话不存在或加载失败')}</p>
          <button type="button" class="btn btn-secondary" id="btn-quiz-err-home">返回主页</button>
        </div>
      </div>
    `;
    containerEl.querySelector('#btn-quiz-err-home')?.addEventListener('click', () => navigate('#/home'));
    return;
  }

  if (session.status === 'completed') {
    setActiveSessionId(session.course_id, null);
    document.body.classList.remove('is-quiz-mode');
    navigate(`#/report/${session.session_id}`);
    return;
  }

  // Sync course accent & load knowledge terms for inline explanation highlighting
  const course = state.courses.find((c) => c.id === session.course_id);
  if (course) {
    applyCourseAccent(course.accent_color);
  }
  setActiveSessionId(session.course_id, session.session_id);

  let terms = state.knowledgeTermsByCourse.get(session.course_id);
  if (!terms) {
    try {
      const termsRes = await api.getKnowledgeTerms(session.course_id);
      terms = termsRes?.terms || [];
      state.knowledgeTermsByCourse.set(session.course_id, terms);
    } catch {
      terms = [];
    }
  }

  const questions = Array.isArray(session.questions) ? session.questions : [];
  if (questions.length === 0) {
    document.body.classList.remove('is-quiz-mode');
    containerEl.innerHTML = `
      <div class="container-narrow">
        <div class="card empty-state">
          <p>本次会话没有可用题目。</p>
          <button type="button" class="btn btn-secondary" id="btn-quiz-empty-home">返回主页</button>
        </div>
      </div>
    `;
    containerEl.querySelector('#btn-quiz-empty-home')?.addEventListener('click', () => navigate('#/home'));
    return;
  }

  // Local interactive session state
  let currentIdx = Math.max(0, questions.findIndex((q) => !q.locked));
  if (currentIdx === -1) currentIdx = 0;

  let pendingSingle = null;
  const pendingMulti = new Set();
  const draftMap = new Map();
  const draftOpenMap = new Map();
  const revealedMap = new Map();
  let lastWrongKey = null;
  let animDirection = '';
  let isSubmitting = false;

  const sessionStartMs = session.started_at ? new Date(session.started_at).getTime() : Date.now();
  let questionStartMs = Date.now();

  function renderCurrentQuestion() {
    const q = questions[currentIdx];
    const total = questions.length;
    const answered = questions.filter((item) => item.locked).length;
    session.answered_count = answered;
    const pct = total > 0 ? Math.round((answered / total) * 100) : 0;

    const isObjective = q.type === 'single_choice' || q.type === 'multiple_choice';
    const confirmSingle = getConfirmSingleChoice();
    const revealed = revealedMap.get(q.q_hash);

    const typeLabel = TYPE_LABELS[q.type] || q.type;
    const diffLabel = q.difficulty === 'hard' ? '较难' : q.difficulty === 'easy' ? '基础' : q.difficulty ? '中等' : '';

    const cardAnimClass = animDirection === 'forward'
      ? 'anim-forward'
      : animDirection === 'back'
        ? 'anim-back'
        : '';
    animDirection = '';

    // Build Options or Subjective HTML
    let interactionHtml = '';
    if (isObjective) {
      const options = Array.isArray(q.options) ? q.options : [];
      const correctKeys = normalizeAnswerKeys(q.correct_answer);
      const userKeys = normalizeAnswerKeys(q.user_answer);

      const optionsHtml = options.map((opt, idx) => {
        const key = opt.key;
        let stateClass = '';
        let statusIcon = '';

        if (q.locked) {
          const isCorrectOpt = correctKeys.includes(key);
          const isUserOpt = userKeys.includes(key);
          if (isCorrectOpt) {
            stateClass = 'is-correct';
            statusIcon = '<span class="option-status-icon" style="color:var(--color-correct)">✓</span>';
          } else if (isUserOpt) {
            stateClass = 'is-wrong';
            statusIcon = '<span class="option-status-icon" style="color:var(--color-wrong)">✕</span>';
          }
        } else if (q.type === 'single_choice' && pendingSingle === key) {
          stateClass = 'is-selected';
        } else if (q.type === 'multiple_choice' && pendingMulti.has(key)) {
          stateClass = 'is-selected';
        }

        return `
          <button type="button" class="option-btn ${stateClass}" data-option-key="${escapeHtml(key)}" ${q.locked ? 'disabled' : ''}>
            <span class="option-key">${escapeHtml(key)}</span>
            <div class="option-text markdown-body" id="opt-text-${idx}"></div>
            ${statusIcon}
          </button>
        `;
      }).join('');

      const showSubmitBtn = !q.locked && (q.type === 'multiple_choice' || (q.type === 'single_choice' && confirmSingle));
      const canSubmit = q.type === 'multiple_choice' ? pendingMulti.size > 0 : Boolean(pendingSingle);

      const multiHintHtml = !q.locked && q.type === 'multiple_choice'
        ? `<p class="text-sm text-secondary" style="margin:0 0 10px">多选题：可点选多个选项，全部选定后点击「提交答案」锁定。</p>`
        : '';

      interactionHtml = `
        ${multiHintHtml}
        <div class="options-list" id="quiz-options-list">${optionsHtml}</div>
        ${showSubmitBtn ? `
          <div class="quiz-submit-row">
            <button type="button" class="btn btn-primary" id="btn-submit-objective" ${canSubmit ? '' : 'disabled'}>
              提交答案
            </button>
          </div>
        ` : ''}
      `;
    } else {
      // Subjective: short_answer / calculation / coding
      const draftVal = q.locked
        ? (typeof q.user_answer === 'string' ? q.user_answer : '')
        : (draftMap.get(q.q_hash) || '');
      const draftOpen = draftOpenMap.get(q.q_hash) || Boolean(draftVal);

      if (!q.locked) {
        interactionHtml = `
          <div class="draft-toggle-wrap">
            <button type="button" class="advanced-toggle" id="btn-toggle-draft">
              <span>${draftOpen ? '▾ 收起草稿区' : '▸ 展开草稿 / 思路笔记（可选）'}</span>
            </button>
            <textarea class="draft-textarea" id="subjective-draft-input" placeholder="可在纸上演算，或在此记录要点..." ${draftOpen ? '' : 'hidden'}>${escapeHtml(draftVal)}</textarea>
          </div>
          ${!revealed ? `
            <div class="quiz-submit-row" style="justify-content:flex-start">
              <button type="button" class="btn btn-primary" id="btn-reveal-subjective">
                查看参考答案并自评
              </button>
            </div>
          ` : ''}
        `;
      } else if (draftVal.trim()) {
        interactionHtml = `
          <div class="answer-block">
            <div class="answer-block-label">我的作答笔记</div>
            <div class="card card-compact" style="background:var(--bg-canvas);white-space:pre-wrap;font-size:0.9rem">${escapeHtml(draftVal)}</div>
          </div>
        `;
      }
    }

    // Answer & Explanation Panel (shown when locked OR subjective revealed)
    const showAnswerPanel = q.locked || Boolean(revealed);
    const refAnswer = q.correct_answer ?? revealed?.correct_answer ?? '';
    const refExplanation = q.explanation ?? revealed?.explanation ?? '';
    const refKeyPoints = q.key_points ?? revealed?.key_points ?? [];
    const kps = q.knowledge_points ?? revealed?.knowledge_points ?? [];

    let verdictBannerHtml = '';
    if (q.locked) {
      const scoreClass = q.is_correct === 1 || q.is_correct === true
        ? 'is-correct'
        : q.is_correct === 0.5
          ? 'is-partial'
          : 'is-wrong';
      const scoreTitle = scoreClass === 'is-correct'
        ? '回答正确 · 已锁定'
        : scoreClass === 'is-partial'
          ? '部分正确 · 已锁定'
          : '未掌握 / 回答有误 · 已锁定';
      verdictBannerHtml = `
        <div class="answer-verdict-banner ${scoreClass}">
          <span>${scoreTitle}</span>
          <span class="mono">${q.earned_score ?? 0} / ${q.max_score ?? 1} 分</span>
        </div>
      `;
    }

    const kpChipsHtml = Array.isArray(kps) && kps.length > 0
      ? `
        <div class="answer-block">
          <div class="answer-block-label">关联知识点（点击新窗口查看讲义切片）</div>
          <div class="kp-chips-row">
            ${kps.map((kp) => {
              const name = typeof kp === 'string' ? kp : kp.name;
              const hash = typeof kp === 'string' ? '' : (kp.kp_hash || '');
              return `
                <a class="kp-chip" href="${escapeHtml(buildKnowledgeUrl(session.course_id, name, hash))}" target="_blank" rel="noopener">
                  # ${escapeHtml(name)}
                </a>
              `;
            }).join('')}
          </div>
        </div>
      `
      : '';

    const keyPointsHtml = Array.isArray(refKeyPoints) && refKeyPoints.length > 0
      ? `
        <div class="answer-block">
          <div class="answer-block-label">踩分要点</div>
          <ul style="margin:0;padding-left:1.3em;font-size:0.9rem">
            ${refKeyPoints.map((pt) => `<li>${escapeHtml(pt)}</li>`).join('')}
          </ul>
        </div>
      `
      : '';

    const selfGradeHtml = !q.locked && !isObjective && revealed
      ? `
        <div class="self-grade-panel">
          <p class="self-grade-title">对照参考答案与踩分点，请诚实自评（选定后将锁定结果）：</p>
          <div class="self-grade-grid">
            <button type="button" class="grade-btn grade-full" data-self-grade="correct">
              完全掌握
              <span>100% 得分</span>
            </button>
            <button type="button" class="grade-btn grade-partial" data-self-grade="partial">
              部分正确
              <span>50% 得分</span>
            </button>
            <button type="button" class="grade-btn grade-zero" data-self-grade="wrong">
              未掌握
              <span>0% 得分</span>
            </button>
          </div>
        </div>
      `
      : '';

    const answerPanelHtml = showAnswerPanel
      ? `
        <div class="answer-panel" id="quiz-answer-panel">
          ${verdictBannerHtml}
          ${!isObjective && refAnswer ? `
            <div class="answer-block">
              <div class="answer-block-label">参考答案</div>
              <div class="markdown-body" id="quiz-ref-answer"></div>
            </div>
          ` : isObjective && refAnswer ? `
            <div class="answer-block">
              <div class="answer-block-label">正确答案：<strong class="mono" style="color:var(--color-correct)">${escapeHtml(Array.isArray(refAnswer) ? refAnswer.join(', ') : String(refAnswer))}</strong></div>
            </div>
          ` : ''}
          ${keyPointsHtml}
          ${refExplanation ? `
            <div class="answer-block">
              <div class="answer-block-label">详细解析（点击高亮词可溯源资料）</div>
              <div class="markdown-body" id="quiz-explanation"></div>
            </div>
          ` : ''}
          ${kpChipsHtml}
          ${selfGradeHtml}
        </div>
      `
      : '';

    const isLast = currentIdx === total - 1;

    containerEl.innerHTML = `
      <div class="container-narrow">
        <div class="quiz-header-bar">
          <div class="quiz-progress-track">
            <div class="quiz-progress-fill" style="width:${pct}%"></div>
          </div>
          <div class="quiz-meta-row">
            <div class="quiz-counter">
              第 ${currentIdx + 1} <span>/ ${total} 题</span>
            </div>
            <div class="quiz-meta-right">
              <span class="quiz-timer" id="quiz-timer">${formatDuration((Date.now() - sessionStartMs) / 1000)}</span>
              <button type="button" class="bookmark-btn ${q.is_bookmarked ? 'is-active' : ''}" id="btn-bookmark" title="${q.is_bookmarked ? '取消收藏' : '收藏题目'}" aria-label="收藏题目">
                <svg width="18" height="18" viewBox="0 0 24 24" fill="${q.is_bookmarked ? 'currentColor' : 'none'}" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <polygon points="12 2 15.09 8.26 22 9.27 17 14.14 18.18 21.02 12 17.77 5.82 21.02 7 14.14 2 9.27 8.91 8.26 12 2"></polygon>
                </svg>
              </button>
            </div>
          </div>
        </div>

        <article class="question-card ${cardAnimClass}" id="quiz-question-card">
          <div class="question-badges">
            <span class="badge badge-accent">${escapeHtml(typeLabel)}</span>
            ${q.module ? `<span class="badge">${escapeHtml(q.module)}</span>` : ''}
            ${diffLabel ? `<span class="badge">${escapeHtml(diffLabel)}</span>` : ''}
            ${q.source ? `<span class="badge">${escapeHtml(q.source)}</span>` : ''}
          </div>

          <div class="question-stem markdown-body" id="quiz-stem"></div>

          ${interactionHtml}
          ${answerPanelHtml}
        </article>
      </div>

      <div class="quiz-bottom-bar">
        <div class="quiz-bottom-inner">
          <button type="button" class="btn btn-secondary" id="btn-prev-q" ${currentIdx === 0 ? 'disabled' : ''}>
            上一题
          </button>
          <button type="button" class="btn btn-secondary" id="btn-answer-sheet">
            答题卡 (${answered}/${total})
          </button>
          ${isLast
            ? `<button type="button" class="btn btn-primary" id="btn-finish-quiz">交卷查看报告</button>`
            : `<button type="button" class="btn btn-primary" id="btn-next-q">下一题</button>`
          }
        </div>
      </div>
    `;

    // Render Markdown + KaTeX + Code Highlight + Knowledge Links
    const stemEl = containerEl.querySelector('#quiz-stem');
    renderMarkdownToElement(stemEl, q.stem || '');

    if (isObjective && Array.isArray(q.options)) {
      q.options.forEach((opt, idx) => {
        const optEl = containerEl.querySelector(`#opt-text-${idx}`);
        if (optEl) renderMarkdownToElement(optEl, opt.text || '');
      });
    }

    const refAnswerEl = containerEl.querySelector('#quiz-ref-answer');
    if (refAnswerEl) {
      const formattedRefAnswer = Array.isArray(refAnswer) ? refAnswer.join('、') : String(refAnswer);
      renderMarkdownToElement(refAnswerEl, formattedRefAnswer);
      highlightKnowledgeInContainer(refAnswerEl, session.course_id, terms);
    }

    const expEl = containerEl.querySelector('#quiz-explanation');
    if (expEl) {
      renderMarkdownToElement(expEl, String(refExplanation));
      highlightKnowledgeInContainer(expEl, session.course_id, terms);
    }

    if (lastWrongKey && q.locked) {
      const wrongBtn = containerEl.querySelector(`[data-option-key="${CSS.escape(lastWrongKey)}"].is-wrong`);
      if (wrongBtn) {
        wrongBtn.style.animation = 'gentleShake 260ms ease';
      }
      lastWrongKey = null;
    }

    bindQuestionEvents(q);
  }

  function bindQuestionEvents(q) {
    // Bookmark toggle
    containerEl.querySelector('#btn-bookmark')?.addEventListener('click', async () => {
      const nextVal = !q.is_bookmarked;
      q.is_bookmarked = nextVal;
      const btn = containerEl.querySelector('#btn-bookmark');
      if (btn) {
        btn.classList.toggle('is-active', nextVal);
        btn.querySelector('svg')?.setAttribute('fill', nextVal ? 'currentColor' : 'none');
      }
      try {
        await api.updateQuestionFlags(session.course_id, { q_hash: q.q_hash, is_bookmarked: nextVal });
      } catch (err) {
        q.is_bookmarked = !nextVal;
        showToast(err.message || '收藏状态更新失败', 'error');
      }
    });

    // Objective options
    containerEl.querySelectorAll('[data-option-key]').forEach((btn) => {
      btn.addEventListener('click', () => {
        if (q.locked || isSubmitting) return;
        const key = btn.dataset.optionKey;
        if (q.type === 'single_choice') {
          if (getConfirmSingleChoice()) {
            pendingSingle = key;
            containerEl.querySelectorAll('[data-option-key]').forEach((b) => {
              b.classList.toggle('is-selected', b.dataset.optionKey === key);
            });
            const subBtn = containerEl.querySelector('#btn-submit-objective');
            if (subBtn) subBtn.disabled = false;
          } else {
            submitAnswer(q, key, null);
          }
        } else if (q.type === 'multiple_choice') {
          if (pendingMulti.has(key)) {
            pendingMulti.delete(key);
          } else {
            pendingMulti.add(key);
          }
          btn.classList.toggle('is-selected', pendingMulti.has(key));
          const subBtn = containerEl.querySelector('#btn-submit-objective');
          if (subBtn) subBtn.disabled = pendingMulti.size === 0;
        }
      });
    });

    containerEl.querySelector('#btn-submit-objective')?.addEventListener('click', () => {
      if (q.locked || isSubmitting) return;
      if (q.type === 'single_choice' && pendingSingle) {
        submitAnswer(q, pendingSingle, null);
      } else if (q.type === 'multiple_choice' && pendingMulti.size > 0) {
        submitAnswer(q, Array.from(pendingMulti).sort(), null);
      }
    });

    // Subjective draft & reveal & self-grade
    const draftInput = containerEl.querySelector('#subjective-draft-input');
    draftInput?.addEventListener('input', () => {
      draftMap.set(q.q_hash, draftInput.value);
    });

    containerEl.querySelector('#btn-toggle-draft')?.addEventListener('click', () => {
      const next = !(draftOpenMap.get(q.q_hash) || (draftInput && !draftInput.hidden));
      draftOpenMap.set(q.q_hash, next);
      if (draftInput) draftInput.hidden = !next;
      const toggle = containerEl.querySelector('#btn-toggle-draft span');
      if (toggle) toggle.textContent = next ? '▾ 收起草稿区' : '▸ 展开草稿 / 思路笔记（可选）';
    });

    containerEl.querySelector('#btn-reveal-subjective')?.addEventListener('click', async (e) => {
      const btn = e.currentTarget;
      btn.disabled = true;
      try {
        const revealData = await api.revealQuestion(session.session_id, q.q_hash);
        revealedMap.set(q.q_hash, revealData);
        renderCurrentQuestion();
      } catch (err) {
        showToast(err.message || '获取参考答案失败', 'error');
        btn.disabled = false;
      }
    });

    containerEl.querySelectorAll('[data-self-grade]').forEach((btn) => {
      btn.addEventListener('click', () => {
        if (q.locked || isSubmitting) return;
        const grade = btn.dataset.selfGrade;
        const userText = draftMap.get(q.q_hash) || '';
        submitAnswer(q, userText, grade);
      });
    });

    // Bottom Navigation
    containerEl.querySelector('#btn-prev-q')?.addEventListener('click', () => goRelative(-1));
    containerEl.querySelector('#btn-next-q')?.addEventListener('click', () => goRelative(1));
    containerEl.querySelector('#btn-answer-sheet')?.addEventListener('click', () => openAnswerSheetDrawer());
    containerEl.querySelector('#btn-finish-quiz')?.addEventListener('click', () => handleFinishQuiz());

    // Touch swipe on quiz card
    const card = containerEl.querySelector('#quiz-question-card');
    if (card) {
      let touchStartX = 0;
      let touchStartY = 0;
      let touchStartTime = 0;
      let ignoreSwipe = false;

      card.addEventListener('touchstart', (e) => {
        if (e.touches.length !== 1) return;
        const target = e.target;
        ignoreSwipe = Boolean(target.closest('.table-scroll, .math-scroll, pre, textarea, input'));
        touchStartX = e.touches[0].clientX;
        touchStartY = e.touches[0].clientY;
        touchStartTime = Date.now();
      }, { passive: true });

      card.addEventListener('touchend', (e) => {
        if (ignoreSwipe || e.changedTouches.length !== 1) return;
        const dx = e.changedTouches[0].clientX - touchStartX;
        const dy = e.changedTouches[0].clientY - touchStartY;
        const dt = Date.now() - touchStartTime;
        if (dt < 550 && Math.abs(dx) > 58 && Math.abs(dx) > Math.abs(dy) * 1.45) {
          if (dx < 0) goRelative(1);
          else goRelative(-1);
        }
      }, { passive: true });
    }
  }

  async function submitAnswer(q, userAnswer, selfGrade) {
    if (q.locked || isSubmitting) return;
    isSubmitting = true;
    const spent = Math.max(1, Math.round((Date.now() - questionStartMs) / 1000));

    try {
      const updated = await api.submitAnswer(session.session_id, {
        q_hash: q.q_hash,
        user_answer: userAnswer,
        self_grade: selfGrade,
        time_spent_sec: spent,
      });

      Object.assign(q, updated, { locked: true });
      pendingSingle = null;
      pendingMulti.clear();

      if (q.type === 'single_choice' && !q.is_correct && typeof userAnswer === 'string') {
        lastWrongKey = userAnswer;
      }

      renderCurrentQuestion();
    } catch (err) {
      if (err.status === 409) {
        showToast('本题已锁定，无法修改作答', 'error');
        const fresh = await api.getQuizSession(session.session_id).catch(() => null);
        if (fresh?.questions?.[currentIdx]) {
          Object.assign(q, fresh.questions[currentIdx]);
          renderCurrentQuestion();
        }
      } else {
        showToast(err.message || '提交作答失败', 'error');
      }
    } finally {
      isSubmitting = false;
    }
  }

  function goToIndex(nextIdx) {
    if (nextIdx < 0 || nextIdx >= questions.length || nextIdx === currentIdx) return;
    animDirection = nextIdx > currentIdx ? 'forward' : 'back';
    currentIdx = nextIdx;
    pendingSingle = null;
    pendingMulti.clear();
    questionStartMs = Date.now();
    renderCurrentQuestion();
    window.scrollTo({ top: 0, behavior: 'smooth' });
  }

  function goRelative(delta) {
    const next = currentIdx + delta;
    if (next >= 0 && next < questions.length) {
      goToIndex(next);
    }
  }

  async function handleFinishQuiz(skipUnansweredCheck = false) {
    const unansweredCount = questions.filter((q) => !q.locked).length;
    if (!skipUnansweredCheck && unansweredCount > 0) {
      openAnswerSheetDrawer(true);
      return;
    }

    try {
      await api.finishQuizSession(session.session_id);
      setActiveSessionId(session.course_id, null);
      cleanupQuiz();
      navigate(`#/report/${session.session_id}`);
    } catch (err) {
      showToast(err.message || '交卷失败，请重试', 'error');
    }
  }

  function openAnswerSheetDrawer(confirmFinish = false) {
    const backdrop = document.getElementById('modal-backdrop');
    if (!backdrop) return;

    const unansweredCount = questions.filter((q) => !q.locked).length;
    const cellsHtml = questions.map((item, idx) => {
      let statusCls = '';
      if (item.locked) {
        if (item.is_correct === 1 || item.is_correct === true) statusCls = 'is-correct';
        else if (item.is_correct === 0.5) statusCls = 'is-partial';
        else statusCls = 'is-wrong';
      }
      return `
        <button type="button" class="sheet-cell ${statusCls} ${idx === currentIdx ? 'is-current' : ''}" data-sheet-idx="${idx}">
          ${idx + 1}
        </button>
      `;
    }).join('');

    backdrop.innerHTML = `
      <div class="modal-panel" role="dialog" aria-modal="true" aria-label="答题卡">
        <div class="modal-header">
          <h3 class="modal-title">答题卡 (${questions.length - unansweredCount}/${questions.length})</h3>
          <button type="button" class="icon-btn" id="modal-close-btn" aria-label="关闭">✕</button>
        </div>
        <div class="modal-body stack-md">
          ${confirmFinish && unansweredCount > 0 ? `
            <div class="answer-verdict-banner is-partial" style="margin-bottom:0">
              <span>还有 ${unansweredCount} 道题未作答，确认提前交卷吗？</span>
            </div>
          ` : ''}
          <div class="sheet-grid">${cellsHtml}</div>
        </div>
        <div class="row-between" style="padding-top:6px;border-top:1px solid var(--border-hairline)">
          <button type="button" class="btn btn-secondary" id="btn-sheet-close">继续答题</button>
          <button type="button" class="btn btn-primary" id="btn-sheet-finish">
            ${unansweredCount > 0 ? '确认提前交卷' : '交卷查看报告'}
          </button>
        </div>
      </div>
    `;
    backdrop.hidden = false;

    const close = () => {
      backdrop.hidden = true;
      backdrop.innerHTML = '';
    };

    backdrop.querySelector('#modal-close-btn')?.addEventListener('click', close);
    backdrop.querySelector('#btn-sheet-close')?.addEventListener('click', close);
    backdrop.addEventListener('click', (e) => {
      if (e.target === backdrop) close();
    }, { once: true });

    backdrop.querySelectorAll('[data-sheet-idx]').forEach((cell) => {
      cell.addEventListener('click', () => {
        const idx = Number(cell.dataset.sheetIdx);
        close();
        goToIndex(idx);
      });
    });

    backdrop.querySelector('#btn-sheet-finish')?.addEventListener('click', () => {
      close();
      handleFinishQuiz(true);
    });
  }

  // Timer & Desktop Keyboard Shortcuts
  const timerHandle = setInterval(() => {
    const el = containerEl.querySelector('#quiz-timer');
    if (el) el.textContent = formatDuration((Date.now() - sessionStartMs) / 1000);
  }, 1000);

  const onKeyDown = (e) => {
    const tag = document.activeElement?.tagName;
    if (tag === 'TEXTAREA' || tag === 'INPUT') return;
    const backdrop = document.getElementById('modal-backdrop');
    if (backdrop && !backdrop.hidden) return;

    if (e.key === 'ArrowLeft') {
      e.preventDefault();
      goRelative(-1);
    } else if (e.key === 'ArrowRight') {
      e.preventDefault();
      goRelative(1);
    } else if (['1', '2', '3', '4'].includes(e.key)) {
      const q = questions[currentIdx];
      if (!q || q.locked) return;
      const idx = Number(e.key) - 1;
      if ((q.type === 'single_choice' || q.type === 'multiple_choice') && q.options?.[idx]) {
        const btn = containerEl.querySelector(`[data-option-key="${CSS.escape(q.options[idx].key)}"]`);
        btn?.click();
      }
    }
  };

  window.addEventListener('keydown', onKeyDown);

  activeCleanup = () => {
    clearInterval(timerHandle);
    window.removeEventListener('keydown', onKeyDown);
  };

  renderCurrentQuestion();
}

function normalizeAnswerKeys(val) {
  if (Array.isArray(val)) return val.map((x) => String(x).trim()).filter(Boolean);
  if (typeof val === 'string' && val.trim()) {
    return val.split(/[,，\s]+/).map((x) => x.trim()).filter(Boolean);
  }
  return [];
}
