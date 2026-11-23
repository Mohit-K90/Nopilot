import { useTheme } from '../hooks/useTheme';

/** Slider switch: a real <button role="switch"> so it works with keyboard and screen readers. */
export function ThemeToggle() {
  const [theme, setTheme] = useTheme();
  const dark = theme === 'dark';
  return (
    <button type="button" role="switch" aria-checked={dark} className="switch"
      onClick={() => setTheme(dark ? 'light' : 'dark')} title={dark ? 'Switch to light mode' : 'Switch to dark mode'}>
      <span className="switch__text">Dark</span>
      <span className="switch__track" aria-hidden="true"><span className="switch__knob" /></span>
    </button>
  );
}
