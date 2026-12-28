/** Theme picked by the visitor; "system" follows the device. */
export type Theme = "system" | "light" | "dark";
export const THEMES: readonly Theme[] = ["system", "light", "dark"];

const STORAGE_KEY = "creneaulibre.theme";

/**
 * Runs in <head> before the first paint, so that the page never flashes in the
 * other theme. Same rule as applyTheme, which takes over afterwards.
 */
export const THEME_SCRIPT = `(function(){try{var t=localStorage.getItem("${STORAGE_KEY}");if(t==="light"||t==="dark")document.documentElement.setAttribute("data-theme",t)}catch(e){}})()`;

const listeners = new Set<() => void>();
/** Choice made on this page, kept even if localStorage is blocked. */
let selected: Theme | null = null;

function readStoredTheme(): Theme {
  try {
    const stored = localStorage.getItem(STORAGE_KEY);
    return stored === "light" || stored === "dark" ? stored : "system";
  } catch {
    return "system";
  }
}

/** Without data-theme, globals.css follows the device. */
function applyTheme(theme: Theme) {
  const root = document.documentElement;
  if (theme === "system") root.removeAttribute("data-theme");
  else root.setAttribute("data-theme", theme);
}

function handleStorage(event: StorageEvent) {
  // key === null: localStorage.clear() from another tab.
  if (event.key !== STORAGE_KEY && event.key !== null) return;
  selected = readStoredTheme();
  applyTheme(selected);
  listeners.forEach((listener) => listener());
}

export function subscribeTheme(listener: () => void) {
  if (listeners.size === 0) window.addEventListener("storage", handleStorage);
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
    if (listeners.size === 0) {
      window.removeEventListener("storage", handleStorage);
    }
  };
}

export const getTheme = (): Theme => (selected ??= readStoredTheme());
export const getServerTheme = (): Theme => "system";

export function setTheme(theme: Theme) {
  selected = theme;
  applyTheme(theme);
  try {
    if (theme === "system") localStorage.removeItem(STORAGE_KEY);
    else localStorage.setItem(STORAGE_KEY, theme);
  } catch {
    // Storage blocked: the choice only lasts for this page.
  }
  listeners.forEach((listener) => listener());
}
