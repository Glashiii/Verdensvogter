package ru.glashiii.Verdensvogter

import android.view.View
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.glashiii.Verdensvogter.maps.ArticleEditorDialog
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class GlossaryNavigationTest {
    @Test
    fun articleEditorResultOpensReaderAndBackReturnsToIndexAfterRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.drawerKnowledge).performClick()
                activity.supportFragmentManager.setFragmentResult(
                    ArticleEditorDialog.RESULT,
                    bundleOf(ArticleEditorDialog.ARTICLE_ID to UUID.randomUUID().toString()),
                )
                assertTrue(activity.findViewById<View>(R.id.glossaryReader).isShown)
            }

            scenario.recreate()
            scenario.onActivity { activity ->
                assertTrue(activity.findViewById<View>(R.id.glossaryReader).isShown)
                activity.onBackPressedDispatcher.onBackPressed()
                assertFalse(activity.findViewById<View>(R.id.glossaryReader).isVisible)
                assertTrue(activity.findViewById<View>(R.id.glossaryIndex).isShown)
                assertFalse(activity.findViewById<View>(R.id.mapContent).isVisible)
            }
        }
    }
}
