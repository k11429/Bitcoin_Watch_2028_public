import { createApp } from 'vue'
import '../../src/style.css'
import MarketDataPreview from './MarketDataPreview.vue'
// Development-only fixture: no live API calls, authentication or collection requests.
createApp(MarketDataPreview).mount('#app')
