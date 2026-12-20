import 'vuetify/styles'
import { createVuetify } from 'vuetify'
import { VApp, VIcon, VMain } from 'vuetify/components'

const colors = {
  primary: '#0B2A5B',
  secondary: '#1D6FE8',
  accent: '#FFB020',
  background: '#EAF3FF',
  surface: '#FFFFFF',
  ink: '#0B2A5B',
  muted: '#64748B',
  border: '#DCE2E8',
  error: '#D32F2F',
  success: '#2E7D32',
  sky: '#7DB8FF',
}

export default createVuetify({
  components: { VApp, VIcon, VMain },
  theme: {
    defaultTheme: 'rampwayLight',
    themes: {
      rampwayLight: { dark: false, colors },
      rampwayDark: {
        dark: true,
        colors: {
          ...colors,
          background: '#07162D',
          surface: '#102849',
          ink: '#F4F8FF',
          muted: '#AFC0D6',
          border: '#29466D',
        },
      },
    },
  },
})
