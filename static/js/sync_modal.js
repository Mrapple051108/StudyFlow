/**
 * StudyFlow Remote Course Sync & Hash Consistency Modal
 *
 * Strict guarantees:
 * 1. Opening this modal ONLY calls GET /api/sync/local (zero remote requests).
 * 2. Remote check (POST /api/sync/check) runs ONLY on explicit button click.
 * 3. No course or file is force-selected after checking; conflict files always
 *    default to unchecked and display an explicit auto-backup warning.
 */
import { api } from './api.js';
import { escapeHtml, showToast } from './store.js';

// In-memory session cache so reopening the modal never triggers a remote request
let lastCheckResult = null;
let cachedConfig = null;
let cachedLocalCourses = [];

const COURSE_STATUS_META = {
  not_installed: { label: '新课程', cls: 'is-new' },
  update_available: { label: '有更新', cls: 'is-update' },
  local_modified: { label: '本地有修改', cls: 'is-conflict' },
  up_to_date: { label: '已最新 ✓', cls: 'is-uptodate' },
  local_only: { label: '仅本地', cls: 'is-local' },
};

const FILE_STATUS_META = {
  new: { label: '新增', cls: 'is-new' },
  remote_updated: { label: '远端更新', cls: 'is-update' },
  conflict: { label: '本地冲突', cls: 'is-conflict' },
  unchanged: { label: '已一致', cls: 'is-uptodate' },
  local_only: { label: '仅本地', cls: 'is-local' },
};

const FILE_KIND_LABELS = {
  meta: '元信息',
  course: '元信息',
  course_meta: '元信息',
  knowledge: '知识点映射',
  knowledge_map: '知识点映射',
  mapping: '知识点映射',
  material: '资料',
  materials: '资料',
  doc: '资料',
  asset: '资源',
  assets: '资源',
  question: '题单',
  questions: '题单',
  bank: '题单',
};

const PACK_DIFFICULTY_META = {
  easy: { label: '偏基础', cls: 'is-easy' },
  medium: { label: '中等', cls: 'is-medium' },
  hard: { label: '进阶', cls: 'is-hard' },
  mixed: { label: '综合', cls: 'is-mixed' },
};

const PACK_GROUP_ORDER = [
  'single_choice',
  'multiple_choice',
  'short_answer',
  'calculation',
  'coding',
  'mixed',
  'other',
];

const PACK_GROUP_LABELS = {
  single_choice: '单选题',
  multiple_choice: '多选题',
  short_answer: '简答题',
  calculation: '计算题',
  coding: '编程题',
  mixed: '综合题单',
  other: '其他题单',
};

function isQuestionFile(f) {
  const key = String(f?.kind || '').toLowerCase();
  return key === 'question' || key === 'questions' || key === 'bank';
}

const FILTER_TABS = [
  { id: 'all', label: '全部' },
  { id: 'update_available', label: '可更新' },
  { id: 'not_installed', label: '未安装' },
  { id: 'local_modified', label: '本地有修改' },
  { id: 'up_to_date', label: '已最新' },
];

function shortHash(hash, len = 10) {
  if (!hash) return '—';
  const s = String(hash);
  if (s.length <= len) return s;
  return s.slice(0, len);
}

function formatBytes(bytes) {
  const n = Number(bytes) || 0;
  if (n <= 0) return '0 B';
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) {
    const kb = n / 1024;
    return `${kb < 10 ? kb.toFixed(1) : Math.round(kb)} KB`;
  }
  return `${(n / (1024 * 1024)).toFixed(2)} MB`;
}

function formatCheckTime(iso) {
  if (!iso) return '';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return String(iso);
  const pad = (v) => String(v).padStart(2, '0');
  return `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
}

function formatSourceLabel(source) {
  if (source === 'manifest') return 'manifest.json 清单';
  if (source === 'github_api') return 'GitHub API';
  return source || '远端仓库';
}

function getKindLabel(kind) {
  const key = String(kind || '').toLowerCase();
  return FILE_KIND_LABELS[key] || kind || '文件';
}

function isSelectableCourse(course) {
  if (!course || course.status === 'up_to_date' || course.status === 'local_only') return false;
  return Array.isArray(course.files) && course.files.some((f) => f.downloadable);
}

function getDefaultFiles(course) {
  if (!course || !Array.isArray(course.files)) return [];
  return course.files.filter((f) => f.downloadable && f.default_selected && f.status !== 'conflict');
}

function getConflictFiles(course) {
  if (!course || !Array.isArray(course.files)) return [];
  return course.files.filter((f) => f.downloadable && f.status === 'conflict');
}

function recomputeCheckSummary(result) {
  if (!result || !Array.isArray(result.courses)) return;
  const summary = {
    total_remote: 0,
    not_installed: 0,
    up_to_date: 0,
    update_available: 0,
    local_modified: 0,
    local_only: 0,
  };
  for (const c of result.courses) {
    if (c.status !== 'local_only') summary.total_remote += 1;
    if (c.status === 'not_installed') summary.not_installed += 1;
    else if (c.status === 'up_to_date') summary.up_to_date += 1;
    else if (c.status === 'update_available') summary.update_available += 1;
    else if (c.status === 'local_modified') summary.local_modified += 1;
    else if (c.status === 'local_only') summary.local_only += 1;
  }
  result.summary = summary;
}

function markSyncedCoursesInCache(result, updatedCourses, selectedMap) {
  if (!lastCheckResult || !Array.isArray(lastCheckResult.courses)) return;
  const updatedById = new Map((updatedCourses || []).map((u) => [u.course_id, u]));

  for (const course of lastCheckResult.courses) {
    const upd = updatedById.get(course.id);
    if (!upd) continue;
    const syncedPaths = selectedMap.get(course.id) || new Set();

    course.installed = true;
    if (upd.course_hash) course.local_course_hash = upd.course_hash;
    if (typeof upd.question_count === 'number') course.local_question_count = upd.question_count;
    if (typeof upd.material_count === 'number') course.local_material_count = upd.material_count;

    const ds = {
      files_to_add: 0,
      files_to_update: 0,
      files_conflict: 0,
      files_unchanged: 0,
      files_local_only: 0,
      questions_added: course.diff_summary?.questions_added || 0,
      questions_removed: course.diff_summary?.questions_removed || 0,
      download_bytes: 0,
    };

    for (const file of course.files || []) {
      if (syncedPaths.has(file.path)) {
        file.status = 'unchanged';
        file.local_sha256 = file.remote_sha256 || file.local_sha256;
        file.downloadable = false;
        file.default_selected = false;
      }
      if (file.status === 'new') {
        ds.files_to_add += 1;
        ds.download_bytes += Number(file.size) || 0;
      } else if (file.status === 'remote_updated') {
        ds.files_to_update += 1;
        ds.download_bytes += Number(file.size) || 0;
      } else if (file.status === 'conflict') {
        ds.files_conflict += 1;
        ds.download_bytes += Number(file.size) || 0;
      } else if (file.status === 'unchanged') {
        ds.files_unchanged += 1;
      } else if (file.status === 'local_only') {
        ds.files_local_only += 1;
      }
    }

    if (ds.files_to_add === 0 && ds.files_to_update === 0 && ds.files_conflict === 0) {
      course.status = 'up_to_date';
      ds.questions_added = 0;
      ds.questions_removed = 0;
    } else if (ds.files_conflict > 0) {
      course.status = 'local_modified';
    } else {
      course.status = 'update_available';
    }
    course.diff_summary = ds;
  }

  recomputeCheckSummary(lastCheckResult);
}

export async function openCourseSyncModal({ onSynced } = {}) {
  const backdrop = document.getElementById('modal-backdrop');
  if (!backdrop) return;

  // Per-open UI state
  let settingsOpen = false;
  let activeFilter = 'all';
  let loadingLocal = true;
  let checking = false;
  let savingConfig = false;
  let applying = false;
  let checkError = '';
  let lastApplyNotice = '';
  let expandedCourses = new Set();
  // Map<courseId, Set<relPath>> — starts EMPTY (no forced selections!)
  const selectedFiles = new Map();
  let closed = false;

  const close = () => {
    if (applying) return;
    closed = true;
    backdrop.onclick = null;
    backdrop.hidden = true;
    backdrop.innerHTML = '';
    document.removeEventListener('keydown', onKeyDown);
  };

  const onKeyDown = (e) => {
    if (e.key === 'Escape' && !applying) close();
  };
  document.addEventListener('keydown', onKeyDown);

  const getSelectionStats = () => {
    let courseCount = 0;
    let fileCount = 0;
    let totalBytes = 0;
    let conflictCount = 0;
    const courseList = lastCheckResult?.courses || [];
    const courseMap = new Map(courseList.map((c) => [c.id, c]));

    for (const [cid, pathSet] of selectedFiles.entries()) {
      if (!pathSet || pathSet.size === 0) continue;
      courseCount += 1;
      const course = courseMap.get(cid);
      const fileMap = new Map((course?.files || []).map((f) => [f.path, f]));
      for (const p of pathSet) {
        fileCount += 1;
        const f = fileMap.get(p);
        if (f) {
          totalBytes += Number(f.size) || 0;
          if (f.status === 'conflict') conflictCount += 1;
        }
      }
    }
    return { courseCount, fileCount, totalBytes, conflictCount };
  };

  const renderSettingsDrawer = () => {
    const cfg = cachedConfig || {};
    return `
      <div class="sync-settings-box" id="sync-settings-box" ${settingsOpen ? '' : 'hidden'}>
        <div class="sync-settings-grid">
          <label class="sync-field">
            <span class="sync-field-label">GitHub 仓库 <small class="text-muted">(owner/repo)</small></span>
            <input type="text" class="text-input mono" id="sync-cfg-repo" value="${escapeHtml(cfg.repo || '')}" placeholder="owner/repo" autocomplete="off" />
          </label>
          <label class="sync-field">
            <span class="sync-field-label">分支</span>
            <input type="text" class="text-input mono" id="sync-cfg-branch" value="${escapeHtml(cfg.branch || 'main')}" placeholder="main" autocomplete="off" />
          </label>
          <label class="sync-field">
            <span class="sync-field-label">代理地址 <small class="text-muted">(可选)</small></span>
            <input type="text" class="text-input mono" id="sync-cfg-proxy" value="${escapeHtml(cfg.proxy_url || '')}" placeholder="http://127.0.0.1:7897" autocomplete="off" />
          </label>
          <label class="sync-field">
            <span class="sync-field-label">Raw 加速镜像前缀 <small class="text-muted">(可选)</small></span>
            <input type="text" class="text-input mono" id="sync-cfg-mirror" value="${escapeHtml(cfg.mirror_prefix || '')}" placeholder="https://ghproxy.net/" autocomplete="off" />
          </label>
          <label class="sync-field sync-field-full">
            <span class="sync-field-label">
              GitHub Token <small class="text-muted">(可选，提高限流额度)</small>
              ${cfg.has_token ? '<span class="sync-status-pill is-uptodate" style="margin-left:6px">已保存</span>' : ''}
            </span>
            <input type="password" class="text-input mono" id="sync-cfg-token" value="" placeholder="${cfg.has_token ? '留空保持当前 Token 不变' : 'ghp_...（仅保存在本地服务端）'}" autocomplete="new-password" />
          </label>
        </div>
        <div class="sync-settings-options">
          <label class="sync-inline-check">
            <input type="checkbox" id="sync-cfg-sysproxy" ${cfg.use_system_proxy ? 'checked' : ''} />
            <span>自动使用系统代理</span>
          </label>
          ${cfg.has_token ? `
            <label class="sync-inline-check">
              <input type="checkbox" id="sync-cfg-clear-token" />
              <span class="text-secondary">清除已保存 Token</span>
            </label>
          ` : ''}
          <button type="button" class="btn btn-primary btn-sm" id="btn-sync-save-cfg" ${savingConfig ? 'disabled' : ''} style="margin-left:auto">
            ${savingConfig ? '保存中...' : '保存设置'}
          </button>
        </div>
      </div>
    `;
  };

  const renderLocalIdleState = () => {
    const items = cachedLocalCourses || [];
    const listHtml = items.length > 0
      ? items.map((c) => `
          <div class="sync-local-row">
            <div class="sync-local-main">
              <span class="sync-course-dot" style="background:${escapeHtml(c.accent_color || '#2563EB')}"></span>
              <div class="sync-local-info">
                <div class="sync-local-name">${escapeHtml(c.name || c.short_name || c.id)}</div>
                <div class="sync-local-meta">
                  ${c.question_count ?? 0} 题 · ${c.material_count ?? 0} 篇资料 · ${c.file_count ?? 0} 个文件
                  ${c.synced_at ? ` · 上次同步 ${escapeHtml(formatCheckTime(c.synced_at))}` : ''}
                </div>
              </div>
            </div>
            <code class="sync-hash-chip" title="本地课程哈希：${escapeHtml(c.course_hash || '')}">${escapeHtml(shortHash(c.course_hash, 12))}</code>
          </div>
        `).join('')
      : '<div class="sync-empty-note">当前本地尚未安装课程。点击上方「检查远端更新」浏览可安装课程。</div>';

    return `
      <div class="sync-idle-banner">
        <span class="sync-idle-dot" aria-hidden="true"></span>
        <span>点击「检查远端更新」拉取远端 <code class="mono">courses/manifest.json</code> 校验哈希一致性（不会自动联网）</span>
      </div>
      <div class="sync-local-section">
        <div class="sync-section-label">当前已安装课程（${items.length}）</div>
        <div class="sync-local-list">${listHtml}</div>
      </div>
    `;
  };

  const renderDiffChips = (course) => {
    const ds = course.diff_summary || {};
    const chips = [];
    if (ds.files_to_add > 0) chips.push(`<span class="sync-diff-chip is-add">+${ds.files_to_add} 新增</span>`);
    if (ds.files_to_update > 0) chips.push(`<span class="sync-diff-chip is-upd">~${ds.files_to_update} 更新</span>`);
    if (ds.files_conflict > 0) chips.push(`<span class="sync-diff-chip is-conflict">⚠ ${ds.files_conflict} 冲突</span>`);
    if (ds.questions_added > 0) chips.push(`<span class="sync-diff-chip is-add">+${ds.questions_added} 题</span>`);
    if (ds.questions_removed > 0) chips.push(`<span class="sync-diff-chip is-muted">-${ds.questions_removed} 题</span>`);
    if (chips.length === 0 && course.status === 'up_to_date') {
      chips.push('<span class="sync-diff-chip is-ok">全部文件哈希一致</span>');
    } else if (chips.length === 0 && course.status === 'local_only') {
      chips.push('<span class="sync-diff-chip is-muted">仅存在于本地，远端无记录</span>');
    }
    return chips.join('');
  };

  const renderCourseCard = (course) => {
    const st = COURSE_STATUS_META[course.status] || { label: course.status, cls: 'is-local' };
    const selectable = isSelectableCourse(course);
    const chosenSet = selectedFiles.get(course.id) || new Set();
    const downloadableFiles = (course.files || []).filter((f) => f.downloadable);
    const conflictFiles = getConflictFiles(course);
    const selectedConflictCount = conflictFiles.filter((f) => chosenSet.has(f.path)).length;
    const isExpanded = expandedCourses.has(course.id);

    const metricsParts = [];
    if (course.status === 'not_installed') {
      const rqText = course.remote_question_count !== null && course.remote_question_count !== undefined
        ? `${course.remote_question_count} 题`
        : '题量待同步统计';
      metricsParts.push(`远端 ${course.remote_material_count ?? 0} 篇资料 · ${rqText}`);
    } else if (course.status === 'local_only') {
      metricsParts.push(`本地 ${course.local_material_count ?? 0} 篇资料 · ${course.local_question_count ?? 0} 题`);
    } else {
      metricsParts.push(`资料 ${course.local_material_count ?? 0} → ${course.remote_material_count ?? 0}`);
      if (course.remote_question_count !== null && course.remote_question_count !== undefined) {
        metricsParts.push(`题目 ${course.local_question_count ?? 0} → ${course.remote_question_count}`);
      } else {
        metricsParts.push(`本地 ${course.local_question_count ?? 0} 题`);
      }
    }
    if (course.diff_summary?.download_bytes > 0 && course.status !== 'up_to_date') {
      metricsParts.push(`约 ${formatBytes(course.diff_summary.download_bytes)}`);
    }

    const hashText = course.status === 'not_installed'
      ? `远端 ${shortHash(course.remote_course_hash, 12)}`
      : course.status === 'local_only'
        ? `本地 ${shortHash(course.local_course_hash, 12)}`
        : `${shortHash(course.local_course_hash, 10)} → ${shortHash(course.remote_course_hash, 10)}`;

    const renderFileRow = (f) => {
      const fst = FILE_STATUS_META[f.status] || { label: f.status, cls: 'is-local' };
      const checked = chosenSet.has(f.path);
      const isQ = isQuestionFile(f);
      const diff = isQ ? PACK_DIFFICULTY_META[String(f.difficulty || '').toLowerCase()] : null;
      const hasCount = isQ && typeof f.question_count === 'number';
      const fHash = f.status === 'new'
        ? shortHash(f.remote_sha256, 8)
        : f.status === 'local_only'
          ? shortHash(f.local_sha256, 8)
          : `${shortHash(f.local_sha256, 8)} → ${shortHash(f.remote_sha256, 8)}`;

      return `
        <label class="sync-file-row ${f.downloadable ? '' : 'is-disabled'} ${f.status === 'conflict' ? 'is-conflict-row' : ''}">
          <input
            type="checkbox"
            class="sync-file-checkbox"
            data-course-id="${escapeHtml(course.id)}"
            data-file-path="${escapeHtml(f.path)}"
            ${checked ? 'checked' : ''}
            ${f.downloadable ? '' : 'disabled'}
          />
          <div class="sync-file-main">
            <div class="sync-file-top">
              ${isQ && f.title
                ? `<span class="sync-pack-title">${escapeHtml(f.title)}</span>`
                : `<span class="sync-file-path mono" title="${escapeHtml(f.path)}">${escapeHtml(f.path)}</span>`}
              ${hasCount ? `<span class="sync-pack-count-pill">${f.question_count} 题</span>` : ''}
              ${diff ? `<span class="pack-diff-badge ${diff.cls}">${escapeHtml(diff.label)}</span>` : ''}
              ${!isQ ? `<span class="sync-file-kind">${escapeHtml(getKindLabel(f.kind))}</span>` : ''}
              <span class="sync-status-pill is-compact ${fst.cls}">${escapeHtml(fst.label)}</span>
            </div>
            ${isQ && f.title ? `<div class="sync-file-path is-subpath mono" title="${escapeHtml(f.path)}">${escapeHtml(f.path)}</div>` : ''}
            ${isQ && f.focus ? `<div class="sync-pack-focus">${escapeHtml(f.focus)}</div>` : ''}
            <div class="sync-file-meta">
              <code class="mono">${escapeHtml(fHash)}</code>
              <span>${formatBytes(f.size)}</span>
              ${f.status === 'conflict' ? '<span class="sync-conflict-note">默认不勾选；覆盖前自动备份本地文件</span>' : ''}
              ${isQ && f.status === 'local_only' ? '<span class="sync-local-safe-note">自建本地题单 · 同步时自动保留，不冲突</span>' : ''}
            </div>
          </div>
        </label>
      `;
    };

    const renderGroupedFiles = (allFiles) => {
      if (!allFiles || allFiles.length === 0) {
        return '<div class="sync-empty-note" style="padding:10px 12px">无文件明细</div>';
      }
      const configFiles = allFiles.filter((f) => !isQuestionFile(f));
      const questionFiles = allFiles.filter((f) => isQuestionFile(f));
      const parts = [];

      if (configFiles.length > 0) {
        parts.push(`
          <div class="sync-file-group">
            <div class="sync-file-group-title">
              <span>课程配置与复习资料</span>
              <span class="sync-file-group-count">${configFiles.length}</span>
            </div>
            ${configFiles.map(renderFileRow).join('')}
          </div>
        `);
      }

      if (questionFiles.length > 0) {
        const byType = new Map();
        for (const qf of questionFiles) {
          const gKey = qf.type_folder || qf.primary_type || 'other';
          if (!byType.has(gKey)) byType.set(gKey, []);
          byType.get(gKey).push(qf);
        }
        const orderedKeys = [
          ...PACK_GROUP_ORDER.filter((k) => byType.has(k)),
          ...Array.from(byType.keys()).filter((k) => !PACK_GROUP_ORDER.includes(k)),
        ];

        parts.push(`
          <div class="sync-file-group">
            <div class="sync-file-group-title">
              <span>题单文件（按题型分组）</span>
              <span class="sync-file-group-count">${questionFiles.length}</span>
            </div>
            ${orderedKeys.map((k) => {
              const items = byType.get(k) || [];
              const label = PACK_GROUP_LABELS[k] || k;
              return `
                <div class="sync-file-subgroup-label">
                  <span>${escapeHtml(label)}</span>
                  <span class="sync-file-group-count">${items.length}</span>
                </div>
                ${items.map(renderFileRow).join('')}
              `;
            }).join('')}
          </div>
        `);
      }

      return parts.join('');
    };

    const filesHtml = isExpanded ? `
      <div class="sync-file-list">
        ${renderGroupedFiles(course.files || [])}
      </div>
    ` : '';

    return `
      <div class="sync-course-card ${chosenSet.size > 0 ? 'is-selected' : ''} ${course.status === 'local_modified' ? 'is-conflict-card' : ''}" data-card-course="${escapeHtml(course.id)}">
        <div class="sync-course-head">
          <div class="sync-course-title-row">
            <input
              type="checkbox"
              class="sync-course-checkbox"
              data-course-check="${escapeHtml(course.id)}"
              aria-label="选择课程 ${escapeHtml(course.name || course.id)}"
              ${!selectable ? 'disabled' : ''}
            />
            <span class="sync-course-dot" style="background:${escapeHtml(course.accent_color || '#2563EB')}"></span>
            <strong class="sync-course-name">${escapeHtml(course.name || course.short_name || course.id)}</strong>
            <span class="sync-status-pill ${st.cls}">${escapeHtml(st.label)}</span>
          </div>
          <code class="sync-hash-chip" title="课程哈希对比">${escapeHtml(hashText)}</code>
        </div>

        <div class="sync-course-metrics">
          ${metricsParts.map((p) => `<span>${escapeHtml(p)}</span>`).join('<span class="sync-dot-sep">·</span>')}
        </div>

        <div class="sync-diff-chips">
          ${renderDiffChips(course)}
          ${conflictFiles.length > 0 ? `
            <button
              type="button"
              class="sync-conflict-toggle ${selectedConflictCount === conflictFiles.length ? 'is-active' : ''}"
              data-toggle-conflicts="${escapeHtml(course.id)}"
              title="勾选或取消本课程全部冲突文件（覆盖时会自动备份本地旧版）"
            >
              ${selectedConflictCount === conflictFiles.length ? '已含冲突覆盖' : `含冲突覆盖 (${conflictFiles.length})`}
            </button>
          ` : ''}
        </div>

        <div class="sync-course-foot">
          <button type="button" class="sync-expand-btn" data-expand-course="${escapeHtml(course.id)}" aria-expanded="${isExpanded ? 'true' : 'false'}">
            <span>${isExpanded ? '收起文件哈希明细' : `查看文件哈希明细 (${(course.files || []).length})`}</span>
            <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" style="transform:rotate(${isExpanded ? '180deg' : '0deg'});transition:transform 140ms ease"><polyline points="6 9 12 15 18 9"></polyline></svg>
          </button>
          ${chosenSet.size > 0 ? `<span class="sync-picked-count">已选 ${chosenSet.size}/${downloadableFiles.length} 个文件</span>` : ''}
        </div>

        ${filesHtml}
      </div>
    `;
  };

  const renderCheckResults = () => {
    const res = lastCheckResult;
    if (!res) return renderLocalIdleState();

    const allCourses = res.courses || [];
    const s = res.summary || {};
    const countForTab = (id) => {
      if (id === 'all') return allCourses.length;
      if (typeof s[id] === 'number') return s[id];
      return allCourses.filter((c) => c.status === id).length;
    };

    const filteredCourses = (res.courses || []).filter((c) => {
      if (activeFilter === 'all') return true;
      return c.status === activeFilter;
    });

    const hasSelectable = (res.courses || []).some((c) => getDefaultFiles(c).length > 0);

    return `
      <div class="sync-summary-strip">
        <div class="sync-summary-meta">
          <span>检查时间：<strong>${escapeHtml(formatCheckTime(res.checked_at))}</strong></span>
          <span class="sync-dot-sep">·</span>
          <span>来源：<code class="mono">${escapeHtml(formatSourceLabel(res.source))}</code></span>
        </div>
        <div class="sync-filter-bar" role="tablist" aria-label="课程状态筛选">
          ${FILTER_TABS.map((t) => `
            <button type="button" class="sync-filter-tab ${activeFilter === t.id ? 'is-active' : ''}" data-filter-tab="${t.id}" role="tab" aria-selected="${activeFilter === t.id ? 'true' : 'false'}">
              <span>${escapeHtml(t.label)}</span>
              <span class="sync-filter-count">${countForTab(t.id)}</span>
            </button>
          `).join('')}
        </div>
      </div>

      <div class="sync-select-toolbar">
        <div class="sync-select-btns">
          <button type="button" class="btn btn-secondary btn-sm" id="btn-sync-select-updates" ${hasSelectable ? '' : 'disabled'}>一键勾选可更新与新课程</button>
          <button type="button" class="btn btn-ghost btn-sm" id="btn-sync-clear-selection">清空选择</button>
        </div>
        <span class="sync-select-note">勾选后才会更新，可随时放弃或按文件精细选择</span>
      </div>

      <div class="sync-course-list">
        ${filteredCourses.length > 0
          ? filteredCourses.map(renderCourseCard).join('')
          : '<div class="sync-empty-note">当前筛选条件下没有课程</div>'
        }
      </div>
    `;
  };

  const syncCheckboxStates = () => {
    const courses = lastCheckResult?.courses || [];
    for (const c of courses) {
      const chosen = selectedFiles.get(c.id) || new Set();
      const downloadable = (c.files || []).filter((f) => f.downloadable);
      const cb = backdrop.querySelector(`[data-course-check="${CSS.escape(c.id)}"]`);
      if (cb) {
        if (downloadable.length === 0 || chosen.size === 0) {
          cb.checked = false;
          cb.indeterminate = false;
        } else if (chosen.size >= downloadable.length) {
          cb.checked = true;
          cb.indeterminate = false;
        } else {
          cb.checked = false;
          cb.indeterminate = true;
        }
      }
      const card = backdrop.querySelector(`[data-card-course="${CSS.escape(c.id)}"]`);
      if (card) {
        card.classList.toggle('is-selected', chosen.size > 0);
        const foot = card.querySelector('.sync-course-foot');
        if (foot) {
          let countEl = foot.querySelector('.sync-picked-count');
          if (chosen.size > 0) {
            if (!countEl) {
              countEl = document.createElement('span');
              countEl.className = 'sync-picked-count';
              foot.appendChild(countEl);
            }
            countEl.textContent = `已选 ${chosen.size}/${downloadable.length} 个文件`;
          } else if (countEl) {
            countEl.remove();
          }
        }
        const conflicts = getConflictFiles(c);
        const conflictBtn = card.querySelector(`[data-toggle-conflicts="${CSS.escape(c.id)}"]`);
        if (conflictBtn && conflicts.length > 0) {
          const pickedConflicts = conflicts.filter((f) => chosen.has(f.path)).length;
          const allPicked = pickedConflicts === conflicts.length;
          conflictBtn.classList.toggle('is-active', allPicked);
          conflictBtn.textContent = allPicked ? '已含冲突覆盖' : `含冲突覆盖 (${conflicts.length})`;
        }
      }
    }
  };

  const updateFooterOnly = () => {
    const stats = getSelectionStats();
    const summaryEl = backdrop.querySelector('#sync-footer-summary');
    const applyBtn = backdrop.querySelector('#btn-sync-apply');
    if (summaryEl) {
      if (stats.fileCount === 0) {
        summaryEl.innerHTML = '<span class="text-muted">未选择任何文件</span>';
      } else {
        summaryEl.innerHTML = `
          <span>已选 <strong>${stats.courseCount}</strong> 门课程 · <strong>${stats.fileCount}</strong> 个文件 · 约 ${escapeHtml(formatBytes(stats.totalBytes))}</span>
          ${stats.conflictCount > 0 ? `<span class="sync-footer-conflict">含 ${stats.conflictCount} 个覆盖文件，将自动备份旧版</span>` : ''}
        `;
      }
    }
    if (applyBtn) {
      applyBtn.disabled = stats.fileCount === 0 || applying || checking;
      applyBtn.innerHTML = applying
        ? '<span class="spinner sync-btn-spinner"></span><span>正在同步...</span>'
        : `同步所选${stats.fileCount > 0 ? ` (${stats.fileCount})` : ''}`;
    }
  };

  const render = () => {
    if (closed) return;
    const prevBody = backdrop.querySelector('.sync-modal-body');
    const prevScrollTop = prevBody ? prevBody.scrollTop : 0;
    const cfg = cachedConfig || {};
    const repoSub = cfg.repo
      ? `${cfg.repo} @ ${cfg.branch || 'main'}`
      : '尚未配置远端仓库';
    const stats = getSelectionStats();

    backdrop.innerHTML = `
      <div class="modal-panel sync-modal-panel" role="dialog" aria-modal="true" aria-label="课程仓库与同步">
        <div class="modal-header sync-modal-header">
          <div class="sync-header-titles">
            <h3 class="modal-title">课程仓库与同步</h3>
            <div class="sync-header-sub mono">${escapeHtml(repoSub)}</div>
          </div>
          <div class="sync-header-actions">
            <button type="button" class="btn btn-secondary btn-sm" id="btn-sync-toggle-settings" aria-expanded="${settingsOpen ? 'true' : 'false'}">
              仓库设置
            </button>
            <button type="button" class="icon-btn" id="modal-close-btn" aria-label="关闭" ${applying ? 'disabled' : ''}>✕</button>
          </div>
        </div>

        <div class="modal-body sync-modal-body">
          ${renderSettingsDrawer()}

          <div class="sync-action-bar">
            <button type="button" class="btn btn-primary btn-sm" id="btn-sync-check" ${checking || applying ? 'disabled' : ''}>
              ${checking
                ? '<span class="spinner sync-btn-spinner"></span><span>正在检查远端...</span>'
                : (lastCheckResult ? '重新检查' : '检查远端更新')}
            </button>
            <span class="sync-action-hint">
              ${checking
                ? '正在拉取 manifest.json 并对比本地 SHA-256...'
                : '仅在点击按钮时联网，不会在打开弹窗或页面加载时自动请求'}
            </span>
          </div>

          ${checkError ? `<div class="sync-alert is-error">${escapeHtml(checkError)}</div>` : ''}
          ${lastApplyNotice ? `<div class="sync-alert is-success">${escapeHtml(lastApplyNotice)}</div>` : ''}

          ${loadingLocal
            ? '<div class="loading-state" style="padding:32px 10px"><div class="spinner"></div><p>正在读取本地课程状态...</p></div>'
            : renderCheckResults()
          }
        </div>

        <div class="sync-footer">
          <div class="sync-footer-summary" id="sync-footer-summary">
            ${stats.fileCount === 0
              ? '<span class="text-muted">未选择任何文件</span>'
              : `<span>已选 <strong>${stats.courseCount}</strong> 门课程 · <strong>${stats.fileCount}</strong> 个文件 · 约 ${escapeHtml(formatBytes(stats.totalBytes))}</span>${stats.conflictCount > 0 ? `<span class="sync-footer-conflict">含 ${stats.conflictCount} 个覆盖文件，将自动备份旧版</span>` : ''}`
            }
          </div>
          <div class="sync-footer-actions">
            <button type="button" class="btn btn-secondary btn-sm" id="btn-sync-cancel" ${applying ? 'disabled' : ''}>暂不更新</button>
            <button type="button" class="btn btn-primary btn-sm" id="btn-sync-apply" ${stats.fileCount === 0 || applying || checking ? 'disabled' : ''}>
              ${applying
                ? '<span class="spinner sync-btn-spinner"></span><span>正在同步...</span>'
                : `同步所选${stats.fileCount > 0 ? ` (${stats.fileCount})` : ''}`}
            </button>
          </div>
        </div>
      </div>
    `;

    syncCheckboxStates();
    bindEvents();
    const nextBody = backdrop.querySelector('.sync-modal-body');
    if (nextBody && prevScrollTop > 0) {
      nextBody.scrollTop = prevScrollTop;
    }
  };

  const bindEvents = () => {
    backdrop.querySelector('#modal-close-btn')?.addEventListener('click', close);
    backdrop.querySelector('#btn-sync-cancel')?.addEventListener('click', close);
    backdrop.onclick = (e) => {
      if (e.target === backdrop && !applying) close();
    };

    backdrop.querySelector('#btn-sync-toggle-settings')?.addEventListener('click', () => {
      settingsOpen = !settingsOpen;
      render();
    });

    backdrop.querySelector('#btn-sync-save-cfg')?.addEventListener('click', async () => {
      if (savingConfig) return;
      const repo = backdrop.querySelector('#sync-cfg-repo')?.value.trim() || '';
      const branch = backdrop.querySelector('#sync-cfg-branch')?.value.trim() || 'main';
      const proxyUrl = backdrop.querySelector('#sync-cfg-proxy')?.value.trim() || '';
      const mirrorPrefix = backdrop.querySelector('#sync-cfg-mirror')?.value.trim() || '';
      const useSystemProxy = Boolean(backdrop.querySelector('#sync-cfg-sysproxy')?.checked);
      const tokenVal = backdrop.querySelector('#sync-cfg-token')?.value.trim() || '';
      const clearToken = Boolean(backdrop.querySelector('#sync-cfg-clear-token')?.checked);

      const payload = {
        repo,
        branch,
        proxy_url: proxyUrl,
        mirror_prefix: mirrorPrefix,
        use_system_proxy: useSystemProxy,
      };
      if (clearToken) {
        payload.clear_token = true;
      } else if (tokenVal) {
        payload.token = tokenVal;
      }

      savingConfig = true;
      render();
      try {
        const updated = await api.updateSyncConfig(payload);
        cachedConfig = updated || cachedConfig;
        settingsOpen = false;
        showToast('仓库设置已保存', 'success');
      } catch (err) {
        showToast(err.message || '保存设置失败', 'error');
      } finally {
        savingConfig = false;
        render();
      }
    });

    backdrop.querySelector('#btn-sync-check')?.addEventListener('click', async () => {
      if (checking || applying) return;
      checking = true;
      checkError = '';
      lastApplyNotice = '';
      selectedFiles.clear();
      render();
      try {
        const res = await api.checkRemoteSync();
        lastCheckResult = res;
        activeFilter = 'all';
        // Strict Requirement #2: NO courses or files force-checked after checking!
        selectedFiles.clear();
      } catch (err) {
        checkError = err.message || '检查远端更新失败，请检查网络、代理或仓库设置';
      } finally {
        checking = false;
        render();
      }
    });

    backdrop.querySelectorAll('[data-filter-tab]').forEach((btn) => {
      btn.addEventListener('click', () => {
        activeFilter = btn.dataset.filterTab || 'all';
        render();
      });
    });

    backdrop.querySelector('#btn-sync-select-updates')?.addEventListener('click', () => {
      selectedFiles.clear();
      for (const course of lastCheckResult?.courses || []) {
        const defaults = getDefaultFiles(course);
        if (defaults.length > 0) {
          selectedFiles.set(course.id, new Set(defaults.map((f) => f.path)));
        }
      }
      render();
    });

    backdrop.querySelector('#btn-sync-clear-selection')?.addEventListener('click', () => {
      selectedFiles.clear();
      render();
    });

    backdrop.querySelectorAll('[data-expand-course]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const cid = btn.dataset.expandCourse;
        if (!cid) return;
        if (expandedCourses.has(cid)) expandedCourses.delete(cid);
        else expandedCourses.add(cid);
        render();
      });
    });

    backdrop.querySelectorAll('[data-toggle-conflicts]').forEach((btn) => {
      btn.addEventListener('click', () => {
        const cid = btn.dataset.toggleConflicts;
        const course = (lastCheckResult?.courses || []).find((c) => c.id === cid);
        if (!course) return;
        const conflicts = getConflictFiles(course);
        const set = selectedFiles.get(cid) || new Set();
        const allPicked = conflicts.length > 0 && conflicts.every((f) => set.has(f.path));
        if (allPicked) {
          conflicts.forEach((f) => set.delete(f.path));
        } else {
          conflicts.forEach((f) => set.add(f.path));
        }
        if (set.size > 0) selectedFiles.set(cid, set);
        else selectedFiles.delete(cid);
        render();
      });
    });

    backdrop.querySelectorAll('[data-course-check]').forEach((cb) => {
      cb.addEventListener('change', () => {
        const cid = cb.dataset.courseCheck;
        const course = (lastCheckResult?.courses || []).find((c) => c.id === cid);
        if (!course) return;

        if (cb.checked) {
          // Select ONLY default_selected files (new + remote_updated), NEVER conflict files!
          const defaults = getDefaultFiles(course);
          if (defaults.length > 0) {
            selectedFiles.set(cid, new Set(defaults.map((f) => f.path)));
          } else {
            // Course only has conflict files: expand details and inform user
            cb.checked = false;
            expandedCourses.add(cid);
            showToast('该课程仅含冲突文件，请在明细中手动勾选或点击「含冲突覆盖」', 'info', 3400);
          }
        } else {
          selectedFiles.delete(cid);
        }
        render();
      });
    });

    backdrop.querySelectorAll('.sync-file-checkbox').forEach((cb) => {
      cb.addEventListener('change', () => {
        const cid = cb.dataset.courseId;
        const fpath = cb.dataset.filePath;
        if (!cid || !fpath) return;
        const set = selectedFiles.get(cid) || new Set();
        if (cb.checked) set.add(fpath);
        else set.delete(fpath);
        if (set.size > 0) selectedFiles.set(cid, set);
        else selectedFiles.delete(cid);
        syncCheckboxStates();
        updateFooterOnly();
      });
    });

    backdrop.querySelector('#btn-sync-apply')?.addEventListener('click', async () => {
      if (applying || checking) return;
      const selections = [];
      for (const [cid, pathSet] of selectedFiles.entries()) {
        if (pathSet && pathSet.size > 0) {
          selections.push({ course_id: cid, files: Array.from(pathSet) });
        }
      }
      if (selections.length === 0) return;

      applying = true;
      checkError = '';
      lastApplyNotice = '';
      render();
      try {
        const result = await api.applyCourseSync({ selections, create_backup: true });
        const totalBackedUp = (result.updated_courses || []).reduce(
          (acc, u) => acc + (Number(u.files_backed_up) || 0),
          0,
        );
        const backupMsg = totalBackedUp > 0 ? `，已自动备份 ${totalBackedUp} 个本地文件` : '';
        const summaryMsg = `同步完成：更新 ${result.total_files_written ?? 0} 个文件${backupMsg}`;
        lastApplyNotice = summaryMsg;
        showToast(summaryMsg, 'success', 3600);

        markSyncedCoursesInCache(result, result.updated_courses, selectedFiles);
        selectedFiles.clear();

        // Refresh local courses list (zero remote requests)
        try {
          const local = await api.getSyncLocal();
          if (local?.config) cachedConfig = local.config;
          if (Array.isArray(local?.local_courses)) cachedLocalCourses = local.local_courses;
        } catch {
          // Non-fatal
        }

        if (typeof onSynced === 'function') {
          await onSynced(result);
        }
      } catch (err) {
        checkError = err.message || '同步失败，请稍后重试';
        showToast(checkError, 'error');
      } finally {
        applying = false;
        render();
      }
    });
  };

  // Show modal immediately and load ONLY local state (zero remote requests!)
  backdrop.hidden = false;
  render();

  try {
    const local = await api.getSyncLocal();
    if (closed) return;
    cachedConfig = local?.config || {};
    cachedLocalCourses = local?.local_courses || [];
  } catch (err) {
    if (closed) return;
    checkError = err.message || '读取本地课程状态失败';
  } finally {
    loadingLocal = false;
    render();
  }
}
