package com.example.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.ModelTraining
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.ui.graphics.vector.ImageVector

enum class NavSection(val title: String) {
    CORE("Core Intelligence"),
    DATA_PREP("Data Prep & Engineering"),
    ANALYTICS_ML("Science & Modeling"),
    OPERATIONS("Automation & Reports")
}

enum class DataMindPage(
    val route: String,
    val title: String,
    val shortTitle: String,
    val icon: ImageVector,
    val section: NavSection
) {
    OVERVIEW("overview", "Overview Dashboard", "Overview", Icons.Rounded.Dashboard, NavSection.CORE),
    UPLOAD("upload", "Dataset Upload Center", "Upload", Icons.Rounded.CloudUpload, NavSection.CORE),
    EXPLORER("explorer", "Dataset Explorer", "Explorer", Icons.Rounded.TableChart, NavSection.CORE),
    QUALITY("quality", "Data Quality Center", "Quality", Icons.AutoMirrored.Rounded.FactCheck, NavSection.DATA_PREP),
    CLEANING("cleaning", "Data Cleaning Workspace", "Cleaning", Icons.Rounded.CleaningServices, NavSection.DATA_PREP),
    ENGINEERING("engineering", "Data Engineering Studio", "ETL Studio", Icons.Rounded.AccountTree, NavSection.DATA_PREP),
    EDA("eda", "EDA Workspace", "EDA", Icons.Rounded.Insights, NavSection.ANALYTICS_ML),
    VISUALIZATION("visualization", "Visualization Studio", "Charts", Icons.Rounded.BarChart, NavSection.ANALYTICS_ML),
    STATISTICS("statistics", "Statistical Analysis", "Stats", Icons.Rounded.Functions, NavSection.ANALYTICS_ML),
    ML_STUDIO("ml_studio", "Machine Learning Studio", "ML Studio", Icons.Rounded.ModelTraining, NavSection.ANALYTICS_ML),
    MODEL_EVAL("model_eval", "Model Evaluation Center", "Model Eval", Icons.Rounded.AutoGraph, NavSection.ANALYTICS_ML),
    AI_CHAT("ai_chat", "AI Data Chat", "AI Chat", Icons.Rounded.AutoAwesome, NavSection.OPERATIONS),
    REPORTS("reports", "Automated Reports", "Reports", Icons.Rounded.Description, NavSection.OPERATIONS),
    PIPELINES("pipelines", "Pipeline Manager", "Pipelines", Icons.AutoMirrored.Rounded.PlaylistPlay, NavSection.OPERATIONS),
    HISTORY("history", "Execution History", "History", Icons.Rounded.History, NavSection.OPERATIONS),
    SETTINGS("settings", "Settings", "Settings", Icons.Rounded.Settings, NavSection.OPERATIONS)
}
