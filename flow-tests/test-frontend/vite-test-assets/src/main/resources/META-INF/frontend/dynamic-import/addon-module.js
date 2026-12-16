// Loaded through import('./dynamic-import/addon-module.js') in a JsSnippets
// method of the jar that holds this file
const marker = document.createElement('span');
marker.id = 'addon-module-loaded';
marker.textContent = 'Add-on module loaded';
document.body.appendChild(marker);
