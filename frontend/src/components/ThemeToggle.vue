<template>
  <span class="theme-toggle">
    <el-tooltip :content="dark ? '切换为浅色模式' : '切换为深色模式'" placement="bottom">
      <el-button class="theme-btn" circle @click="toggle">
        <el-icon :size="16">
          <Moon v-if="dark" />
          <Sunny v-else />
        </el-icon>
      </el-button>
    </el-tooltip>
  </span>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { Moon, Sunny } from '@element-plus/icons-vue'
import { isDark, setDark } from '../utils/theme'

const dark = ref(isDark())

function toggle() {
  dark.value = !dark.value
  setDark(dark.value)
}
</script>

<style scoped>
/* 根元素承接外部传入的定位类(el-tooltip 会吞掉 class 透传) */
.theme-toggle { display: inline-flex; }
.theme-btn {
  border-color: var(--mz-border);
  background: var(--mz-surface-trans);
  color: var(--mz-text);
  backdrop-filter: blur(10px);
  transition: transform 0.2s, box-shadow 0.2s;
}
.theme-btn:hover { transform: translateY(-2px) rotate(8deg); box-shadow: var(--mz-shadow-hover); }
</style>
