<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue';
import { api, timeLabel } from './api';
import { roles, eligibleManagers, departmentFor, draftForStorage, restoreDraft, editableProfile, profileForSave, profileInputError, phoneError, inspectIdCard, requiresManager, emergencyPhoneError, organizationGroups, organizationTree, accountInputError, departmentLabel } from './admin-state';
import { createNoticeNoteEditor } from './notice-note';
import { extractContract, onboardingBody } from './onboarding';
import OrganizationTree from './OrganizationTree.vue';
import CrmAdmin from './CrmAdmin.vue';

const session = ref(null), booting = ref(true), loginBusy = ref(false);
const username = ref(''), password = ref(''), loginError = ref('');
const users = ref([]), loading = ref(false), saving = ref(false), loadError = ref('');
const formError = ref(''), notice = ref(''), success = ref(''), refreshedAt = ref(null);
const search = ref(''), roleFilter = ref(''), statusFilter = ref(''), departmentFilter = ref('');
const emptyForm = () => ({ id: null, username: '', displayName: '', role: 'STAFF', managerId: '', password: '',
  departmentName: '', phone: '', idCard: '', birthDate: '', gender: '', hireDate: '', emergencyContact: '', emergencyPhone: '', address: '' });
const form = reactive(emptyForm());
const baseline = ref(JSON.stringify(form));
const contract = ref(null);
const contractKey = ref(0);
function clearContract() {
  contractKey.value++;
  contract.value = null;
}
watch(() => form.role, role => { if (role === 'ADMIN') clearContract(); });
async function chooseContract(event) {
  const file = event.target.files[0];
  clearContract();
  formError.value = '';
  if (!file) return;
  if (!/\.pdf$/i.test(file.name) || file.size > 1000000 || file.size < 5) {
    formError.value = '请选择不超过 1 MB 的 PDF。'; return;
  }
  const key = contractKey.value;
  contract.value = { file, title:file.name.replace(/\.pdf$/i,'').slice(0,120), signedOn:'', startOn:'', endOn:'', reading:true };
  try {
    const fields = await extractContract(file);
    if (key !== contractKey.value) return;
    Object.assign(contract.value,fields);
    if (!form.displayName && fields.name) form.displayName = fields.name;
    if (!form.phone && fields.phone) form.phone = fields.phone;
  } catch {
    // Leave all date fields editable for scanned or encrypted files.
  } finally {
    if (key === contractKey.value) contract.value.reading = false;
  }
}
const dirty = computed(() => !!contract.value || JSON.stringify(form) !== baseline.value);
const isAdmin = computed(() => session.value?.role === 'ADMIN');
const crmAccess = ref(null), crmAccessError = ref('');
const hasCrmWeb = computed(() => crmAccess.value?.revenue ||
  crmAccess.value?.permissions.some(code => ['SHOP_IMPORT', 'FINANCE', 'CONTRACTS'].includes(code)));
const activeTab = ref('accounts');
const notices = ref([]), noticeLoading = ref(false), noticeSaving = ref(false), noticeError = ref(''), noticeSuccess = ref('');
const emptyNotice = () => ({ id: null, title: '', content: '', sortOrder: 0, enabled: true });
const noticeForm = reactive(emptyNotice());
const noteEditor = createNoticeNoteEditor({ request: api, getSession: () => session.value, onExpire: expire });
const noteState = noteEditor.state;
const noteDirty = computed(() => noteState.content !== noteState.baseline);
const enabledNoticeCount = computed(() => notices.value.filter(notice => notice.enabled).length);
let noticeSessionVersion = 0, noticeLoadVersion = 0, noticeMutationVersion = 0, noticeSelectionVersion = 0;
let noticeLoadController;
function noticeContext() {
  const version = noticeSessionVersion, token = session.value?.token, userId = session.value?.userId;
  return { token, current: () => version === noticeSessionVersion && token === session.value?.token
    && userId === session.value?.userId && isAdmin.value };
}
function invalidateNoticeLoad() {
  noticeLoadVersion++; noticeLoadController?.abort(); noticeLoading.value = false;
}
function resetNotices() {
  noticeSessionVersion++; noticeMutationVersion++; noticeSelectionVersion++;
  invalidateNoticeLoad(); noteEditor.reset(); notices.value = [];
  Object.assign(noticeForm, emptyNotice());
  noticeSaving.value = false; noticeError.value = ''; noticeSuccess.value = '';
}
function beginNoticeMutation() {
  invalidateNoticeLoad();
  const context = noticeContext(), version = ++noticeMutationVersion;
  noticeSaving.value = true;
  return { token: context.token, current: () => context.current() && version === noticeMutationVersion };
}
function noticeFailure(error) {
  if ([401, 403].includes(error.status)) expire(error);
  else if (error.name !== 'AbortError') noticeError.value = error.message;
}
function sortNotices() { notices.value = [...notices.value].sort((a, b) => a.sortOrder - b.sortOrder || a.id - b.id); }
function chooseNotice(notice = null) {
  if (noticeSaving.value || noteState.saving || (notice && notice.id === noticeForm.id)) return;
  if ((notice?.id ?? null) !== noticeForm.id && !discardNote()) return;
  noticeSelectionVersion++;
  Object.assign(noticeForm, emptyNotice(), notice ? { id: notice.id, title: notice.title, content: notice.content, sortOrder: notice.sortOrder, enabled: notice.enabled } : {});
  noticeError.value = ''; noticeSuccess.value = '';
  noteEditor.select(noticeForm.id);
}
function discardNote() { return !noteState.saving && (!noteDirty.value || window.confirm('我的备注有未保存的修改，是否放弃？')); }
async function loadNotices() {
  if (!isAdmin.value || noticeSaving.value) return;
  invalidateNoticeLoad(); noticeLoadController = new AbortController();
  const context = noticeContext(), version = noticeLoadVersion;
  const current = () => context.current() && version === noticeLoadVersion;
  noticeLoading.value = true; noticeError.value = '';
  try {
    const result = await api('/admin/company-notices', { token: context.token, signal: noticeLoadController.signal });
    if (!current()) return;
    notices.value = result; sortNotices();
  } catch (error) { if (current()) noticeFailure(error); }
  finally { if (current()) noticeLoading.value = false; }
}
function switchTab(tab) { activeTab.value = tab; if (tab === 'notices' && !notices.value.length) loadNotices(); }
async function saveNotice() {
  if (noticeSaving.value || !isAdmin.value) return;
  noticeError.value = ''; noticeSuccess.value = '';
  if (!noticeForm.title.trim()) { noticeError.value = '标题不能为空。'; return; }
  if (!noticeForm.content.trim()) { noticeError.value = '内容不能为空。'; return; }
  const id = noticeForm.id, editing = id !== null, selection = noticeSelectionVersion, submitted = JSON.stringify(noticeForm);
  const payload = { title: noticeForm.title.trim(), content: noticeForm.content.trim(), sortOrder: Number(noticeForm.sortOrder) || 0, enabled: noticeForm.enabled };
  const { token, current } = beginNoticeMutation();
  try {
    const result = await api(editing ? '/admin/company-notices/' + id : '/admin/company-notices', { token, method: editing ? 'PATCH' : 'POST', body: payload });
    if (!current()) return;
    notices.value = editing ? notices.value.map(notice => notice.id === result.id ? result : notice) : [...notices.value, result];
    sortNotices();
    if (selection === noticeSelectionVersion && id === noticeForm.id && submitted === JSON.stringify(noticeForm)) {
      Object.assign(noticeForm, result);
      noteEditor.select(result.id);
    }
    noticeSuccess.value = result.title + ' 已' + (editing ? '更新' : '发布') + '。';
  } catch (error) { if (current()) noticeFailure(error); }
  finally { if (current()) noticeSaving.value = false; }
}
async function toggleNotice(notice) {
  if (noticeSaving.value || !isAdmin.value) return;
  const id = notice.id, enabled = notice.enabled, selection = noticeSelectionVersion;
  noticeError.value = ''; noticeSuccess.value = '';
  const { token, current } = beginNoticeMutation();
  try {
    const result = await api('/admin/company-notices/' + id, { token, method: 'PATCH', body: { enabled: !enabled } });
    if (!current()) return;
    notices.value = notices.value.map(item => item.id === result.id ? result : item); sortNotices();
    if (selection === noticeSelectionVersion && noticeForm.id === id && noticeForm.enabled === enabled) noticeForm.enabled = result.enabled;
    noticeSuccess.value = result.title + ' 已' + (result.enabled ? '启用' : '停用') + '。';
  } catch (error) { if (current()) noticeFailure(error); }
  finally { if (current()) noticeSaving.value = false; }
}
const managers = computed(() => eligibleManagers(users.value, form.role, form.id));
const canHaveManager = computed(() => requiresManager(form.role));
const selectedManagerValid = computed(() => !form.managerId || managers.value.some(user => String(user.id) === String(form.managerId)));
const roleName = value => roles.find(role => role.value === value)?.label || value;
const displayName = user => user.role === 'ADMIN' ? '管理员' : user.displayName || user.username;
const managerName = id => users.value.find(user => String(user.id) === String(id))?.displayName || users.value.find(user => String(user.id) === String(id))?.username || (id ? `账号 #${id}` : '未设置');
const usersById = computed(() => new Map(users.value.map(user => [String(user.id), user])));
const departments = computed(() => users.value.filter(user => user.role === 'DEPT_HEAD'));
const formDepartment = computed(() => departmentFor(usersById.value, form));
const departmentOf = user => user.role === 'FOUNDER' || user.role === 'ADMIN' ? '—' : departmentLabel(departmentFor(usersById.value, user));
const orgSearch = ref(''), orgView = ref('list');
const rosterGroups = computed(() => organizationGroups(users.value, orgSearch.value));
const organization = computed(() => organizationTree(users.value, orgSearch.value));
const leaving = ref(false);
const statusDialog = ref(null), statusTarget = ref(null), statusError = ref('');
let statusTrigger;
const formOriginal = computed(() => usersById.value.get(String(form.id)));
const idInfo = computed(() => inspectIdCard(form.idCard));
const accountBirthday = computed(() => idInfo.value.birthDate ||
  (formOriginal.value && form.idCard === (formOriginal.value.idCard ?? '') ? formOriginal.value.birthDate ?? '' : ''));
const numberInputErrors = reactive({ phone: '', emergencyPhone: '', idCard: '' });
const emergencyError = computed(() => numberInputErrors.emergencyPhone || emergencyPhoneError(form,formOriginal.value));
const accountPhoneError = computed(() => numberInputErrors.phone || (form.phone.trim() ? phoneError({ phone: form.phone }) : ''));
const idCardError = computed(() => numberInputErrors.idCard || idInfo.value.error);
const numberInputRules = {
  phone: { pattern: /^[0-9]{0,11}$/, message: '手机号只能输入数字，最多 11 位。' },
  emergencyPhone: { pattern: /^[0-9]{0,11}$/, message: '紧急联系电话只能输入数字，最多 11 位。' },
  idCard: { pattern: /^(?:[0-9]{0,17}|[0-9]{17}[0-9Xx])$/, message: '身份证号最多 18 位，前 17 位只能输入数字，末位可为数字或 X。' },
};
function editNumber(field, event) {
  const input = event.target, rule = numberInputRules[field];
  let value = input.value;
  // Deleting an earlier digit also removes the displaced final X.
  if (field === 'idCard' && event.inputType?.startsWith('delete') && /^[0-9]{0,16}[Xx]$/.test(value)) value = value.slice(0, -1);
  if (!rule.pattern.test(value)) {
    input.value = form[field];
    numberInputErrors[field] = rule.message;
    return;
  }
  if (field === 'idCard') value = value.toUpperCase();
  if (input.value !== value) input.value = value;
  numberInputErrors[field] = '';
  form[field] = value;
}
function guardNumberPaste(field, event) {
  const pasted = event.clipboardData?.getData('text/plain');
  if (!pasted) return;
  const { value, selectionStart, selectionEnd } = event.target;
  const next = value.slice(0, selectionStart) + pasted + value.slice(selectionEnd);
  const rule = numberInputRules[field];
  if (!rule.pattern.test(next)) {
    event.preventDefault();
    numberInputErrors[field] = next.length > (field === 'idCard' ? 18 : 11)
      ? (field === 'idCard' ? '身份证号最多 18 位，请检查复制的内容。' : '手机号最多 11 位，请检查复制的内容。')
      : rule.message;
  }
}
const textInputErrors = reactive({ username: '', displayName: '' });
const accountTextRules = {
  username: { pattern: /^[A-Za-z0-9_]{0,64}$/, message: '账号只能填写字母、数字或下划线。' },
  displayName: { pattern: /^[\p{Script=Han}A-Za-z]*(?: [\p{Script=Han}A-Za-z]*)*$/u, message: '姓名只能填写中文或英文字母。' },
};
function editAccountText(field, event) {
  const input = event.target, rule = accountTextRules[field];
  if (event.isComposing) return;
  if (!rule.pattern.test(input.value) || input.value.length > 64) {
    input.value = form[field]; textInputErrors[field] = rule.message; return;
  }
  textInputErrors[field] = '';
  form[field] = input.value;
}
function guardAccountTextPaste(field, event) {
  const pasted = event.clipboardData?.getData('text/plain');
  if (!pasted) return;
  const { value, selectionStart, selectionEnd } = event.target;
  const next = value.slice(0, selectionStart) + pasted + value.slice(selectionEnd);
  if (next.length > 64 || !accountTextRules[field].pattern.test(next)) {
    event.preventDefault(); textInputErrors[field] = accountTextRules[field].message;
  }
}

function editRosterAccount(user) {
  if (chooseUser(user) !== false) activeTab.value = 'accounts';
}
const filteredUsers = computed(() => {
  const query = search.value.trim().toLowerCase();
  return users.value.filter(user => (!query || `${user.username} ${displayName(user)}`.toLowerCase().includes(query))
    && (!roleFilter.value || user.role === roleFilter.value)
    && (!departmentFilter.value || String(departmentFor(usersById.value, user)?.id) === departmentFilter.value)
    && (!statusFilter.value || (statusFilter.value === 'disabled') === user.disabled));
});
const enabledCount = computed(() => users.value.filter(user => !user.disabled).length);
const scope = user => ({ server: window.location.origin, userId: user.userId });
const draftKey = user => `pandora-admin-draft:${window.location.origin}:${user.userId}`;
let loadController, loadVersion = 0, memoryRecovery = null;
const readCache = key => { try { return JSON.parse(sessionStorage.getItem(key) || 'null'); } catch { return null; } };
const writeCache = (key, value) => { try { sessionStorage.setItem(key, JSON.stringify(value)); } catch { /* The current form still works when browser storage is unavailable. */ } };
const removeCache = key => { try { sessionStorage.removeItem(key); } catch { /* Storage is optional. */ } };

function resetForm(user = null) {
  clearContract();
  numberInputErrors.phone = '';
  numberInputErrors.emergencyPhone = '';
  numberInputErrors.idCard = '';
  textInputErrors.username = ''; textInputErrors.displayName = '';
  Object.assign(form, emptyForm(), user ? { id: user.id, username: user.username, role: user.role, ...editableProfile(user), displayName: user.role === 'ADMIN' ? '' : user.displayName ?? '', departmentName: user.departmentName ?? '', managerId: user.managerId == null ? '' : String(user.managerId) } : {});
  baseline.value = JSON.stringify(form);
  formError.value = ''; notice.value = '';
}
function rememberDraft() {
  if (!isAdmin.value) return;
  if (!dirty.value) { removeCache(draftKey(session.value)); return; }
  writeCache(draftKey(session.value), draftForStorage(scope(session.value), form));
}
function endSession(message = '', preserve = false) {
  if (session.value) {
    if (preserve && isAdmin.value && dirty.value) {
      rememberDraft();
      memoryRecovery = { ...scope(session.value), form: { ...form } };
    } else {
      removeCache(draftKey(session.value)); memoryRecovery = null;
    }
  }
  loadController?.abort(); loadVersion++;
  removeCache('pandora-admin-session'); removeCache('pandora-session');
  closeStatusDialog();
  session.value = null; users.value = []; loading.value = false;
  crmAccess.value = null; crmAccessError.value = '';
  resetNotices();
  resetForm(); success.value = ''; loadError.value = ''; loginError.value = message;
}
function logout() { if (discardNote()) endSession(); }
function expire(error) {
  endSession(`${error.message} 未保存的账号信息会在同一管理员重新登录后恢复。`, true);
}
function chooseUser(user = null, discardPrompt = '当前表单有未保存的修改，是否放弃并切换？') {
  if (saving.value) return false;
  if (user && form.id === user.id) return true;
  if (dirty.value && !window.confirm(discardPrompt)) return false;
  if (session.value) removeCache(draftKey(session.value));
  memoryRecovery = null; resetForm(user); success.value = '';
}
async function loadUsers() {
  if (!isAdmin.value) return;
  loadController?.abort(); loadController = new AbortController();
  const version = ++loadVersion;
  loading.value = true; loadError.value = '';
  try {
    const result = await api('/admin/users', { token: session.value.token, signal: loadController.signal });
    if (version !== loadVersion) return;
    const me = result.find(user => user.id === session.value.userId);
    if (!me || me.disabled || me.role !== 'ADMIN') {
      expire(new Error('此账号已无法使用账号管理，请重新登录。')); return;
    }
    users.value = result; refreshedAt.value = new Date().toISOString();
    session.value = { ...session.value, displayName: me.displayName };
    writeCache('pandora-admin-session', session.value);
  } catch (error) {
    if (version !== loadVersion || error.name === 'AbortError') return;
    if ([401, 403].includes(error.status)) expire(error);
    else loadError.value = error.message;
  } finally { if (version === loadVersion) loading.value = false; }
}
async function establish(user) {
  session.value = user; resetForm(); search.value = ''; orgSearch.value = ''; orgView.value = 'list'; roleFilter.value = ''; statusFilter.value = ''; departmentFilter.value = '';
  activeTab.value = 'accounts'; resetNotices();
  crmAccess.value = null; crmAccessError.value = '';
  writeCache('pandora-admin-session', user);
  if (user.role !== 'ADMIN') { await loadCrmAccess(); return; }
  const recovered = restoreDraft(readCache(draftKey(user)), scope(user));
  if (recovered) {
    Object.assign(form, recovered, editableProfile(recovered));
    if (memoryRecovery?.server === scope(user).server && memoryRecovery?.userId === user.userId) Object.assign(form, memoryRecovery.form);
    notice.value = '已恢复未保存的账号信息，请检查后保存。刷新过页面时，请重新填写所需密码。';
  }
  memoryRecovery = null;
  await loadUsers();
}
async function loadCrmAccess() {
  const token = session.value?.token;
  if (!token) return;
  crmAccessError.value = '';
  try {
    const result = await api('/crm/capabilities', { token });
    if (session.value?.token === token) crmAccess.value = result;
  } catch (error) {
    if (session.value?.token !== token) return;
    if (error.status === 401) endSession(error.message);
    else crmAccessError.value = error.status === 404 ? '' : error.message;
  }
}
function expireCrm(error) {
  if (isAdmin.value) expire(error);
  else endSession(error.message);
}
async function login() {
  if (loginBusy.value) return;
  loginBusy.value = true; loginError.value = '';
  try {
    const user = await api('/auth/login', { method: 'POST', body: { username: username.value.trim(), password: password.value } });
    password.value = ''; await establish(user);
  } catch (error) { loginError.value = error.message; }
  finally { loginBusy.value = false; }
}
async function saveUser() {
  if (saving.value || !isAdmin.value) return;
  formError.value = ''; success.value = '';
  if (!form.id && (form.username.trim().length < 3 || form.username.trim().length > 64)) { formError.value = '账号须为 3–64 个字符。'; return; }
  if ((!form.id || form.password) && (form.password.length < 6 || form.password.length > 72)) { formError.value = '密码须为 6–72 个字符。'; return; }
  const original = formOriginal.value;
  const validationError = numberInputErrors.phone || numberInputErrors.emergencyPhone || numberInputErrors.idCard || accountInputError(form, users.value) || profileInputError(form, original);
  if (validationError) { formError.value = validationError; return; }
  const entry = !form.id && form.role !== 'ADMIN' ? contract.value : null;
  if (entry) {
    if (entry.reading || !entry.title.trim() || !entry.signedOn || !entry.startOn || !entry.endOn) {
      formError.value = '请补全合同名称和日期。'; return;
    }
    if (entry.endOn < entry.startOn || entry.endOn < entry.signedOn) {
      formError.value = '合同到期日不能早于签订日或生效日。'; return;
    }
  }
  const changeManager = !original || original.role !== form.role || String(original.managerId ?? '') !== form.managerId;
  if (canHaveManager.value && !selectedManagerValid.value) { formError.value = '请选择角色更高且已启用的直属上级。'; return; }
  const editing = form.id !== null;
  const profile = profileForSave(form, original);
  delete profile.birthDate;
  const payload = { ...profile };
  for (const [field, value] of Object.entries(form.role === 'ADMIN' ? { role: form.role } : { role: form.role, displayName: form.displayName.trim() })) {
    if (!original || original[field] !== value) payload[field] = value;
  }
  if (form.role === 'DEPT_HEAD' && (original?.departmentName ?? '') !== form.departmentName.trim()) payload.departmentName = form.departmentName.trim();
  if (editing) {
    if (changeManager) {
      if (form.managerId) payload.managerId = Number(form.managerId); else payload.clearManager = true;
    }
    if (form.password) payload.password = form.password;
  } else Object.assign(payload, { username: form.username.trim(), password: form.password, managerId: form.managerId ? Number(form.managerId) : null });
  saving.value = true;
  try {
    const result = await api(editing ? `/admin/users/${form.id}` : entry ? '/admin/users/onboard' : '/admin/users', { token: session.value.token, method: editing ? 'PATCH' : 'POST', body: onboardingBody(payload, entry) });
    users.value = editing ? users.value.map(user => user.id === result.id ? result : user) : [...users.value, result];
    removeCache(draftKey(session.value)); memoryRecovery = null;
    const changedSelf = result.id === session.value.userId;
    const resetOwnPassword = changedSelf && Boolean(payload.password);
    resetForm(result);
    if (changedSelf && (result.disabled || result.role !== 'ADMIN' || resetOwnPassword)) {
      endSession('账号修改已保存，请使用当前账号信息重新登录。'); return;
    }
    if (changedSelf) { session.value.displayName = result.displayName; writeCache('pandora-admin-session', session.value); }
    success.value = `${displayName(result)}的账号已${editing ? '更新' : entry ? '创建，合同已归档' : '创建'}。`;
  } catch (error) {
    if ([401, 403].includes(error.status)) expire(error);
    else {
      formError.value = error.message + (!editing ? ' 若连接在提交后中断，请先刷新列表确认账号是否已创建。' : '');
      rememberDraft();
    }
  } finally { saving.value = false; }
}
async function openStatusDialog(user, event, offboard = false) {
  if (saving.value || loading.value || !isAdmin.value) return;
  leaving.value = offboard;
  statusTarget.value = user;
  statusTrigger = event.currentTarget;
  statusError.value = '';
  await nextTick();
  if (statusDialog.value && !statusDialog.value.open) statusDialog.value.showModal();
}
function closeStatusDialog() {
  if (statusDialog.value?.open) statusDialog.value.close();
}
function onStatusClosed() {
  statusTarget.value = null;
  statusError.value = '';
  if (statusTrigger?.isConnected) statusTrigger.focus();
  statusTrigger = null;
}
async function confirmStatus() {
  const target = statusTarget.value;
  if (!target || saving.value || !isAdmin.value) return;
  const disabled = !target.disabled;
  saving.value = true;
  statusError.value = '';
  success.value = '';
  try {
    const updated = leaving.value ? await api(`/admin/users/${target.id}/offboard`, {
      token: session.value.token, method: 'POST',
    }) : await api(`/admin/users/${target.id}`, {
      token: session.value.token, method: 'PATCH', body: { disabled },
    });
    users.value = users.value.map(user => user.id === updated.id ? updated : user);
    closeStatusDialog();
    if (updated.id === session.value.userId && updated.disabled) {
      endSession('当前账号已停用。', true); return;
    }
    success.value = updated.leftOn ? `${displayName(updated)}已于 ${updated.leftOn} 离职。` : `${displayName(updated)}的账号已${updated.disabled ? '停用' : '启用'}。`;
  } catch (error) {
    if ([401, 403].includes(error.status)) expire(error);
    else statusError.value = error.message;
  } finally { saving.value = false; }
}

watch(form, rememberDraft, { deep: true });
watch(() => form.role, () => { if (!canHaveManager.value) form.managerId = ''; if (form.role !== 'DEPT_HEAD') form.departmentName = ''; });
function beforeUnload(event) { if (isAdmin.value && (dirty.value || noteDirty.value || noteState.saving)) { rememberDraft(); event.preventDefault(); event.returnValue = ''; } }
onMounted(async () => {
  const saved = readCache('pandora-admin-session');
  if (saved?.token && saved?.userId && roles.some(role => role.value === saved.role)) await establish(saved);
  booting.value = false;
  window.addEventListener('beforeunload', beforeUnload);
});
onBeforeUnmount(() => { loadController?.abort(); resetNotices(); window.removeEventListener('beforeunload', beforeUnload); });
</script>

<template>
  <div v-if="booting" class="boot" role="status">正在打开潘多拉…</div>
  <main v-else-if="!session" class="login-layout">
    <section class="login-story">
      <div class="brand"><span class="brand-mark">P</span><span>潘多拉<span class="brand-en">PANDORA</span></span></div>
      <div class="story-content">
        <h1>让每一位同事，<br>各就其位。</h1>
        <p>潘多拉智能掌上日志系统</p>
        <div class="org-art" aria-hidden="true"><span>创始人</span><i></i><span>部门 · 团队</span><i></i><span>每一位同事</span></div>
      </div>
      <div class="story-foot">账号管理 · 组织架构 · 公司事项</div>
    </section>
    <section class="login-side"><div class="login-card"><h2>工作台登录</h2>
      <form @submit.prevent="login"><label for="username">账号</label><input id="username" v-model="username" autocomplete="username" required maxlength="64" :disabled="loginBusy"><label for="password">密码</label><input id="password" v-model="password" type="password" autocomplete="current-password" required :disabled="loginBusy"><p v-if="loginError" class="error" role="alert">{{ loginError }}</p><button class="button primary login-button" :disabled="loginBusy">{{ loginBusy ? '正在登录…' : '登录' }}</button></form>
    </div></section>
  </main>
  <main v-else-if="!isAdmin && hasCrmWeb" class="main-content crm-standalone">
    <header class="crm-session"><div class="brand"><span class="brand-mark">P</span><span>{{ session.displayName || '潘多拉' }}</span></div><button class="button secondary" @click="logout">退出登录</button></header>
    <CrmAdmin :key="session.token" :session="session" :capabilities="crmAccess" :users="[]" @expired="expireCrm" />
  </main>
  <main v-else-if="!isAdmin" class="app-guidance"><section class="panel guidance-card"><div class="brand"><span class="brand-mark">P</span><span>潘多拉</span></div><h1>请前往 Android App</h1><p>{{ session.displayName || username }}，你当前的角色是「{{ roleName(session.role) }}」。</p><p>请用同一账号登录 App。若刚获得 Web 权限，可重新检查。</p><p v-if="crmAccessError" class="error" role="alert">{{ crmAccessError }}</p><button class="button secondary" @click="loadCrmAccess">检查 Web 权限</button> <button class="button primary" @click="logout">返回登录</button></section></main>
  <div v-else class="workspace">
    <aside class="sidebar"><div class="brand"><span class="brand-mark">P</span><span>潘多拉</span></div><nav aria-label="管理导航"><button type="button" class="nav-item" :class="{ 'active-nav': activeTab === 'accounts' }" @click="switchTab('accounts')">▦ <strong>账号管理</strong></button><button type="button" class="nav-item" :class="{ 'active-nav': activeTab === 'organization' }" @click="switchTab('organization')">⌘ <strong>组织架构</strong></button><button type="button" class="nav-item" :class="{ 'active-nav': activeTab === 'notices' }" @click="switchTab('notices')">★ <strong>公司十大事项</strong></button><button type="button" class="nav-item" :class="{ 'active-nav': activeTab === 'crm' }" @click="switchTab('crm')">◎ <strong>业务授权</strong></button></nav><div class="profile"><div class="avatar" aria-hidden="true">管</div><div><strong>管理员</strong></div><button @click="logout" :disabled="saving || noticeSaving || noteState.saving" title="退出登录" aria-label="退出登录">↪</button></div></aside>
    <main class="main-content">
      <CrmAdmin v-if="activeTab === 'crm'" :key="session.token" :session="session" :capabilities="{ administrator: true, permissions: [] }" :users="users" @expired="expireCrm" />
      <template v-if="activeTab === 'accounts'">
      <header class="page-header"><div><h1>账号管理</h1></div><div class="account-total"><strong>{{ users.length }}</strong><span>个账号 · {{ enabledCount }} 个启用</span></div></header>
      <section class="toolbar panel" aria-label="筛选账号"><div class="filter-fields"><div class="search-field"><label for="search">搜索账号</label><input id="search" v-model="search" placeholder="账号或姓名" type="search"></div><div><label for="role-filter">角色</label><select id="role-filter" v-model="roleFilter"><option value="">全部角色</option><option v-for="role in roles" :key="role.value" :value="role.value">{{ role.label }}</option></select></div><div><label for="department-filter">部门</label><select id="department-filter" v-model="departmentFilter"><option value="">全部部门</option><option v-for="department in departments" :key="department.id" :value="String(department.id)">{{ departmentLabel(department) }}</option></select></div><div><label for="status-filter">状态</label><select id="status-filter" v-model="statusFilter"><option value="">全部状态</option><option value="enabled">启用</option><option value="disabled">停用</option></select></div></div><button class="button secondary" @click="loadUsers" :disabled="loading || saving">{{ loading ? '刷新中…' : '↻ 刷新' }}</button></section>
      <p v-if="success" class="success" role="status">✓ {{ success }}</p><p v-if="loadError" class="error" role="alert">{{ loadError }} <button class="text-button" @click="loadUsers" :disabled="loading || saving">重新加载</button></p>
      <div class="account-grid account-management-grid"><section class="panel directory"><div class="section-heading"><h2>全部账号 <span>{{ filteredUsers.length }}</span></h2><span v-if="refreshedAt">刷新于 {{ timeLabel(refreshedAt) }}</span></div><p v-if="loading && !users.length" class="empty-state" role="status">正在读取账号…</p><p v-else-if="!filteredUsers.length" class="empty-state">{{ loadError ? '账号列表暂不可用，请重试。' : users.length ? '没有符合筛选条件的账号。' : '暂无账号。' }}</p><div v-else class="table-scroll"><table><thead><tr><th scope="col">账号 / 姓名</th><th scope="col">角色 / 直属上级 / 部门</th><th scope="col">状态</th><th scope="col"><span class="sr-only">操作</span></th></tr></thead><tbody><tr v-for="user in filteredUsers" :key="user.id" :class="{ selected: form.id === user.id }"><td><strong>{{ displayName(user) }} <small v-if="user.id === session.userId">我</small></strong><span class="account-username">{{ user.username }}</span></td><td>{{ roleName(user.role) }}<span class="account-manager">{{ managerName(user.managerId) }}</span><span class="account-department">{{ departmentOf(user) }}</span></td><td><span class="badge" :class="{ disabled: user.disabled }">{{ user.leftOn ? '已离职' : user.disabled ? '停用' : '启用' }}</span></td><td class="account-row-actions"><span v-if="user.leftOn">离职于 {{ user.leftOn }}</span><template v-else><button type="button" class="text-button" :aria-label="`编辑${user.username}`" :disabled="saving" @click="chooseUser(user)">编辑</button><button type="button" class="text-button status-action" :class="{ 'danger-text': !user.disabled }" :aria-label="`${user.disabled ? '启用' : '停用'}${user.username}`" :disabled="saving || loading" @click="openStatusDialog(user, $event)">{{ user.disabled ? '启用' : '停用' }}</button><button v-if="user.role !== 'ADMIN'" type="button" class="text-button danger-text" :disabled="saving || loading" @click="openStatusDialog(user, $event, true)">办理离职</button></template></td></tr></tbody></table></div></section>
        <section class="panel account-editor"><div class="editor-heading"><div><h2>{{ form.id ? '编辑账号' : '新建账号' }}</h2></div><button v-if="form.id" class="button secondary small" @click="chooseUser()" :disabled="saving">＋ 新建</button></div><p v-if="notice" class="notice" role="status">{{ notice }}</p>
          <form novalidate @submit.prevent="saveUser"><fieldset :disabled="saving"><section class="form-section" aria-labelledby="account-basic-title"><h3 id="account-basic-title">账号与组织</h3><label for="account-username">账号 <span v-if="!form.id">必填</span></label><input id="account-username" :value="form.username" @input="editAccountText('username', $event)" @paste="guardAccountTextPaste('username', $event)" :aria-invalid="!!textInputErrors.username" placeholder="字母、数字或下划线" autocomplete="off" :readonly="form.id !== null" required minlength="3" maxlength="64"><p v-if="textInputErrors.username" class="field-help field-invalid" role="status">{{ textInputErrors.username }}</p><template v-if="form.role !== 'ADMIN'"><label for="display-name">姓名 <span>必填</span></label><input id="display-name" :value="form.displayName" @input="editAccountText('displayName', $event)" @compositionend="editAccountText('displayName', $event)" @paste="guardAccountTextPaste('displayName', $event)" :aria-invalid="!!textInputErrors.displayName" autocomplete="off" required maxlength="64" placeholder="请输入姓名"><p v-if="textInputErrors.displayName" class="field-help field-invalid" role="status">{{ textInputErrors.displayName }}</p></template><label for="account-role">角色</label><select id="account-role" v-model="form.role"><option v-for="role in roles" :key="role.value" :value="role.value">{{ role.label }}</option></select><template v-if="form.role === 'DEPT_HEAD'"><label for="department-name">部门名称</label><input id="department-name" v-model="form.departmentName" maxlength="64" placeholder="例如：技术研发部"></template><label for="account-manager">直属上级 <span>{{ canHaveManager ? '必填' : '无需设置' }}</span></label><select id="account-manager" v-model="form.managerId" :disabled="!canHaveManager" :required="canHaveManager"><option value="">{{ canHaveManager ? '请选择直属上级' : '无需设置' }}</option><option v-if="!selectedManagerValid" :value="form.managerId" disabled>{{ managerName(form.managerId) }}（请重新选择）</option><option v-for="manager in managers" :key="manager.id" :value="String(manager.id)">{{ displayName(manager) }} · {{ roleName(manager.role) }}</option></select><p v-if="canHaveManager" class="department-preview"><span>所属部门</span><strong>{{ formDepartment === form ? form.departmentName.trim() || '尚未填写部门名称' : departmentLabel(formDepartment) }}</strong></p></section><section class="form-section" aria-labelledby="account-profile-title"><h3 id="account-profile-title">员工档案</h3><label for="account-phone">账号手机号 <span>必填</span></label><input id="account-phone" :value="form.phone" @input="editNumber('phone', $event)" @paste="guardNumberPaste('phone', $event)" type="tel" inputmode="numeric" autocomplete="off" required maxlength="11" placeholder="11 位手机号" :aria-invalid="!!accountPhoneError" aria-describedby="account-phone-help"><p v-show="accountPhoneError" id="account-phone-help" class="field-help field-invalid" aria-live="polite">{{ accountPhoneError }}</p><label for="account-idcard">身份证号 <span>必填</span></label><input id="account-idcard" :value="form.idCard" @input="editNumber('idCard', $event)" @paste="guardNumberPaste('idCard', $event)" autocomplete="off" required maxlength="18" placeholder="18 位，末位可为 X" :aria-invalid="!!idCardError" aria-describedby="id-card-help"><p v-show="idCardError" id="id-card-help" class="field-help field-invalid" aria-live="polite">{{ idCardError }}</p><div class="form-pair"><div><label for="account-birth">出生日期 <span>身份证自动填写</span></label><input id="account-birth" :value="accountBirthday" type="date" readonly></div><div><label for="account-gender">性别 <span>选填</span></label><select id="account-gender" v-model="form.gender"><option value="">未填写</option><option value="MALE">男</option><option value="FEMALE">女</option><option value="UNSPECIFIED">不透露</option></select></div></div><div class="form-pair"><div><label for="account-hire">入职日期 <span>选填</span></label><input id="account-hire" v-model="form.hireDate" type="date"></div><div><label for="account-ec">紧急联系人 <span>选填</span></label><input id="account-ec" v-model="form.emergencyContact" maxlength="64" autocomplete="off"></div></div><label for="account-ep">紧急联系电话 <span>选填</span></label><input id="account-ep" :value="form.emergencyPhone" @input="editNumber('emergencyPhone', $event)" @paste="guardNumberPaste('emergencyPhone', $event)" maxlength="11" inputmode="numeric" autocomplete="off" type="tel" :aria-invalid="!!emergencyError" aria-describedby="emergency-phone-help"><p id="emergency-phone-help" class="field-help" :class="{ 'field-invalid': emergencyError }" aria-live="polite">{{ emergencyError || '11 位手机号。' }}</p><label for="account-address">住址 <span>选填</span></label><input id="account-address" v-model="form.address" maxlength="255" autocomplete="off"></section>
            <section v-if="!form.id && form.role !== 'ADMIN'" class="form-section" aria-labelledby="contract-title">
              <h3 id="contract-title">入职合同</h3>
              <label v-if="!contract">上传合同 <span>选填 · PDF，最大 1 MB</span>
                <input type="file" accept=".pdf,application/pdf" @change="chooseContract">
              </label>
              <template v-else>
                <p class="field-help" style="overflow-wrap:anywhere">{{ contract.file.name }} · <button class="text-button" type="button" @click="clearContract">移除</button></p>
                <p v-if="contract.reading" role="status">正在识别合同…</p>
                <template v-else>
                  <p class="field-help" role="status">{{ contract.name || contract.signedOn || contract.endOn ? '请核对姓名、手机号和合同日期。' : '未识别到合同信息，请手动填写。' }}</p>
                  <p v-if="contract.name && contract.name !== form.displayName" class="field-invalid">合同姓名：{{ contract.name }}，请核对员工姓名。</p>
                  <p v-if="contract.phone && contract.phone !== form.phone" class="field-invalid">合同电话：{{ contract.phone }}，请核对账号手机号。</p>
                  <label>合同名称<input v-model="contract.title" required maxlength="120"></label>
                  <label>签订日期<input v-model="contract.signedOn" type="date" required></label>
                  <div class="form-pair">
                    <label>生效日期<input v-model="contract.startOn" type="date" required></label>
                    <label>到期日期<input v-model="contract.endOn" :min="contract.startOn" type="date" required></label>
                  </div>
                </template>
              </template>
            </section>
            <section class="form-section" aria-labelledby="account-password-title"><h3 id="account-password-title">登录设置</h3><label for="account-password">{{ form.id ? '重置密码' : '初始密码' }} <span>{{ form.id ? '选填' : '6–72 个字符' }}</span></label><input id="account-password" v-model="form.password" type="password" autocomplete="new-password" :required="!form.id" minlength="6" maxlength="72" :placeholder="form.id ? '留空则不修改' : '设置初始密码'"></section><p v-if="form.id === session.userId" class="field-help">修改自己的角色或密码后，需要重新登录。</p><p v-if="formError" class="error" role="alert">{{ formError }}</p><div class="editor-actions account-editor-actions"><span v-if="dirty">有未保存的修改</span><button type="button" class="button secondary" @click="chooseUser(null, form.id ? '是否放弃未保存的修改？' : '是否清空已填写的内容？')">{{ form.id ? '取消' : '清空表单' }}</button><button type="submit" class="button primary" :disabled="saving || loading || Boolean(loadError) || contract?.reading">{{ saving ? '正在保存…' : form.id ? '保存修改' : contract ? '创建账号并归档' : '创建账号' }}</button></div></fieldset></form>
        </section></div></template>
      <template v-if="activeTab === 'organization'">
        <header class="page-header"><h1>组织架构</h1><button type="button" class="button secondary" @click="loadUsers" :disabled="loading || saving">刷新</button></header>
        <div class="panel organization-toolbar" aria-label="组织架构筛选和查看方式">
          <div class="organization-search">
            <label for="org-search">搜索组织架构</label>
            <input id="org-search" v-model="orgSearch" type="search" placeholder="姓名、账号、部门或角色">
          </div>
          <div class="organization-views" role="group" aria-label="查看方式">
            <button type="button" :aria-pressed="orgView === 'list'" @click="orgView = 'list'">列表查看</button>
            <button type="button" :aria-pressed="orgView === 'tree'" @click="orgView = 'tree'">树状图查看</button>
          </div>
        </div>
        <p v-if="loading && !users.length" class="panel empty-state" role="status">正在读取组织架构…</p>
        <p v-else-if="loadError" class="error" role="alert">{{ loadError }}</p>
        <p v-else-if="!(orgView === 'list' ? rosterGroups.length : organization.length)" class="panel empty-state">{{ orgSearch.trim() ? '没有匹配的成员或部门。' : '暂无业务成员。' }}</p>
        <template v-else-if="orgView === 'list'">
          <section v-for="group in rosterGroups" :key="group.id" class="panel org-roster">
            <div class="section-heading"><h2>{{ group.label }} <span>{{ group.rows.length }} 人</span></h2></div>
            <ul class="org-list">
              <li v-for="row in group.rows" :key="row.user.id" class="org-row" :style="{ '--report-depth': row.depth }">
                <div class="org-member">
                  <span v-if="row.depth" class="org-branch" aria-hidden="true">↳</span>
                  <button type="button" class="text-button" @click="editRosterAccount(row.user)">{{ displayName(row.user) }}</button>
                  <span class="org-role">{{ roleName(row.user.role) }}</span>
                  <span v-if="row.user.disabled" class="badge disabled">停用</span>
                </div>
                <span v-if="row.user.managerId" class="org-manager">直属上级：{{ managerName(row.user.managerId) }}</span>
              </li>
            </ul>
          </section>
        </template>
        <OrganizationTree v-else :nodes="organization" :department-ids="departments.map(department => department.id)" @edit="editRosterAccount" />
      </template><template v-if="activeTab === 'notices'">
      <header class="page-header"><div><h1>公司十大重要事项</h1></div><div class="account-total"><strong>{{ enabledNoticeCount }}</strong><span>条启用 · 上限 10</span></div></header>
      <p v-if="noticeSuccess" class="success" role="status">✓ {{ noticeSuccess }}</p><p v-if="noticeError" class="error" role="alert">{{ noticeError }}</p>
      <div class="account-grid"><section class="panel directory"><div class="section-heading"><h2>全部事项 <span>{{ notices.length }}</span></h2><button class="button secondary small" @click="loadNotices" :disabled="noticeLoading || noticeSaving">{{ noticeLoading ? '刷新中…' : '↻ 刷新' }}</button></div><p v-if="noticeLoading && !notices.length" class="empty-state" role="status">正在读取事项…</p><p v-else-if="!notices.length" class="empty-state">暂无公司事项，右侧可发布第一条。</p><ul v-else class="notice-list"><li v-for="notice in notices" :key="notice.id" class="notice-row" :class="{ selected: noticeForm.id === notice.id }" @click="chooseNotice(notice)"><div class="notice-main"><strong>{{ notice.sortOrder }}. {{ notice.title }}</strong><span class="notice-state" :class="{ disabled: !notice.enabled }">{{ notice.enabled ? '已在列' : '已停用' }}</span></div><button class="text-button" :disabled="noticeSaving" @click.stop="toggleNotice(notice)">{{ notice.enabled ? '停用' : '启用' }}</button></li></ul></section>
        <section class="panel account-editor"><div class="editor-heading"><div><h2>{{ noticeForm.id ? '编辑事项' : '发布事项' }}</h2></div><button v-if="noticeForm.id" class="button secondary small" @click="chooseNotice()" :disabled="noticeSaving || noteState.saving">＋ 新建</button></div>
          <form @submit.prevent="saveNotice"><fieldset :disabled="noticeSaving"><label for="notice-title">标题</label><input id="notice-title" v-model="noticeForm.title" maxlength="128" required placeholder="例如：本月安全巡查"><label for="notice-content">内容</label><textarea id="notice-content" v-model="noticeForm.content" rows="6" required placeholder="填写事项说明"></textarea><div class="form-pair"><div><label for="notice-order">排序 <span>数字越小越靠前</span></label><input id="notice-order" v-model.number="noticeForm.sortOrder" type="number" min="0" max="999"></div><div><label for="notice-enabled">状态</label><select id="notice-enabled" v-model="noticeForm.enabled"><option :value="true">启用</option><option :value="false">停用</option></select></div></div><div class="editor-actions"><button class="button primary" :disabled="noticeSaving || noticeLoading">{{ noticeSaving ? '正在保存…' : noticeForm.id ? '保存事项' : '发布事项' }}</button></div></fieldset></form>
          <div class="note-editor"><h3>我的备注 <span>仅本人可见</span></h3><p v-if="!noticeForm.id" class="muted">先选择左侧一条事项，再写自己的备注。</p><template v-else><p v-if="noteState.loading" class="muted" role="status">正在读取备注…</p><label for="notice-note">备注内容 <span>最多 2000 字，清空后保存可删除备注</span></label><textarea id="notice-note" v-model="noteState.content" maxlength="2000" rows="4" :disabled="noteState.saving || noteState.loading || !noteState.loaded" placeholder="写下你对这条事项的理解或待办"></textarea><p v-if="noteState.error" class="error" role="alert">{{ noteState.error }} <button v-if="!noteState.loaded" type="button" class="text-button" :disabled="noteState.loading" @click="noteEditor.load">重新读取</button></p><p v-if="noteState.success" class="success" role="status">✓ {{ noteState.success }}</p><div class="editor-actions"><button type="button" class="button secondary" :disabled="noteState.saving || noteState.loading || !noteState.loaded || !noteDirty" @click="noteEditor.save">{{ noteState.saving ? '正在保存…' : noteDirty ? '保存我的备注' : '备注已保存' }}</button></div></template></div>
        </section></div></template>
      <dialog ref="statusDialog" class="status-dialog" aria-labelledby="status-title" aria-describedby="status-description"
        @close="onStatusClosed" @cancel.prevent="!saving && closeStatusDialog()">
        <div v-if="statusTarget" class="status-dialog-body">
          <span class="status-icon" aria-hidden="true">!</span>
          <h2 id="status-title">{{ leaving ? '确认办理离职？' : statusTarget.disabled ? '是否启用此账号？' : '是否停用此账号？' }}</h2>
          <p id="status-description">{{ displayName(statusTarget) }}（{{ statusTarget.username }}）{{ leaving ? '将记录今天为离职日期，停用账号并保留历史档案。请确认已完成工作交接，离职后无法直接启用。' : statusTarget.disabled ? '启用后可重新登录。' : '停用后将无法登录。' }}</p>
          <p v-if="statusError" class="error" role="alert">{{ statusError }}</p>
          <div class="status-dialog-actions">
            <button type="button" class="button secondary" autofocus :disabled="saving" @click="closeStatusDialog">取消</button>
            <button type="button" class="button" :class="!leaving && statusTarget.disabled ? 'primary' : 'danger-button'" :disabled="saving" @click="confirmStatus">{{ leaving ? '确认离职' : statusTarget.disabled ? '确认启用' : '确认停用' }}</button>
          </div>
        </div>
      </dialog>
    </main>
  </div>
</template>
