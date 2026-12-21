import { createApp } from 'vue'
import '@fontsource-variable/noto-sans-kr'
import '../../src/style.css'
import ZoneEventsPreview from './ZoneEventsPreview.vue'

// Development-only local fixture. No API, authentication, database, or dashboard state is accessed.
createApp(ZoneEventsPreview).mount('#app')
