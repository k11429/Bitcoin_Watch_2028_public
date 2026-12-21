import { createApp } from 'vue'
import '../../src/style.css'
import Ir06Preview from './Ir06Preview.vue'

// Development-only fixture: injected responses, no authenticated or live API calls.
createApp(Ir06Preview).mount('#app')
