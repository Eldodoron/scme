import { defineConfig } from 'vitepress'
import { withMermaid } from 'vitepress-plugin-mermaid'

export default withMermaid(
  defineConfig({
    title: 'SCME Wiki',
    description: 'Developer API, Datapack & KubeJS 7.2 Documentation for Spatial Chunk Management Engine (SCME)',
    base: '/scme/',
    srcDir: 'wiki',
    rewrites: {
      'README.md': 'index.md'
    },
    lastUpdated: true,
    cleanUrls: true,
    ignoreDeadLinks: false,

    themeConfig: {
      nav: [
        { text: 'Home', link: '/' },
        { text: 'Datapacks', link: '/datapacks' },
        { text: 'KubeJS 7.2', link: '/kubejs' },
        { text: 'Java API', link: '/java-api' },
        { text: 'GitHub', link: 'https://github.com/Eldodoron/scme' }
      ],

      sidebar: [
        {
          text: 'Overview',
          items: [
            { text: 'Wiki Home & Architecture', link: '/' }
          ]
        },
        {
          text: 'Modpack & Map Makers',
          items: [
            { text: 'Datapack Guide', link: '/datapacks' },
            { text: 'KubeJS 7.2 Guide', link: '/kubejs' }
          ]
        },
        {
          text: 'Mod Developers',
          items: [
            { text: 'Java API Guide', link: '/java-api' }
          ]
        }
      ],

      socialLinks: [
        { icon: 'github', link: 'https://github.com/Eldodoron/scme' }
      ],

      editLink: {
        pattern: 'https://github.com/Eldodoron/scme/edit/main/docs/wiki/:path',
        text: 'Edit this page on GitHub'
      },

      search: {
        provider: 'local'
      },

      footer: {
        message: 'Released under the MIT License.',
        copyright: 'Spatial Chunk Management Engine (SCME) — API 1.0.0 · Minecraft 1.21.1 NeoForge'
      }
    }
  })
)
