<script setup lang="ts">
import { computed } from 'vue'
import MarkdownIt from 'markdown-it'
import DOMPurify from 'dompurify'

const props = defineProps<{ source: string }>()
const md = new MarkdownIt({ html: false })
const html = computed(() => DOMPurify.sanitize(md.render(props.source), {
  ALLOWED_TAGS: ['p','h1','h2','h3','h4','h5','h6','ul','ol','li','pre','code','blockquote',
    'em','strong','a','table','thead','tbody','tr','th','td','br','hr','s'],
  ALLOWED_ATTR: ['href','title']
}))
</script>

<template><div class="markdown" v-html="html"></div></template>
