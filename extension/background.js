// Toolbar button opens the full NoteTalker page in a tab. (The sidebar is available from View > Sidebars.)
const api = globalThis.browser ?? globalThis.chrome;

api.action.onClicked.addListener(() => {
  api.tabs.create({ url: api.runtime.getURL('app.html') });
});
