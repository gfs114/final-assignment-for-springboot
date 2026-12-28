<script setup>
import { ref } from 'vue'
import { useRoute } from 'vue-router'
import CorrectionList from '../../components/device/CorrectionList.vue'
import ArticleSubmissionReviewList from '../../components/admin/ArticleSubmissionReviewList.vue'

const section = ref(useRoute().query.section === 'submissions' ? 'submissions' : 'review')
</script>

<template>
  <section class="workbench-sheet corrections-sheet" aria-label="审核中心">
    <el-tabs v-model="section">
      <el-tab-pane label="纠错工单" name="review">
        <CorrectionList v-if="section === 'review'" mode="review" />
      </el-tab-pane>
      <el-tab-pane label="测评投稿" name="submissions">
        <ArticleSubmissionReviewList v-if="section === 'submissions'" mode="review" />
      </el-tab-pane>
      <el-tab-pane label="纠错日志" name="audit">
        <CorrectionList v-if="section === 'audit'" mode="audit" />
      </el-tab-pane>
      <el-tab-pane label="投稿日志" name="submission-logs">
        <ArticleSubmissionReviewList v-if="section === 'submission-logs'" mode="audit" />
      </el-tab-pane>
    </el-tabs>
  </section>
</template>

<style scoped>
.corrections-sheet {
  padding: 0.5rem 1.25rem 1rem;
}

.corrections-sheet :deep(.el-tabs__header) {
  margin-block-end: 0;
}
</style>
