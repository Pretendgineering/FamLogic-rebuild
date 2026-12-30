import { mount } from 'svelte';
import './styles/tokens.gen.css';
import './styles/base.css';
import './styles/reading.css';
import App from './App.svelte';
import { applyPrefs, readPrefs } from './ui/mode';
import { applyReading, readReading } from './ui/reading';
import { applyVision, readVision } from './ui/vision';

applyPrefs(document.documentElement, readPrefs(localStorage), window.matchMedia('(prefers-color-scheme: dark)').matches);
applyReading(document.documentElement, readReading(localStorage));
applyVision(document.documentElement, readVision(localStorage));

export default mount(App, { target: document.getElementById('app')! });
