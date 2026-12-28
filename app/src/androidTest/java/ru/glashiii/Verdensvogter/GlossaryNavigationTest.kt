package ru.glashiii.Verdensvogter

import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.View
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.glashiii.Verdensvogter.maps.ArticleEditorDialog
import ru.glashiii.Verdensvogter.maps.MapDatabase
import ru.glashiii.Verdensvogter.maps.MapRepository
import ru.glashiii.Verdensvogter.maps.MapsViewModel
import ru.glashiii.Verdensvogter.maps.WORLD_ID
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class GlossaryNavigationTest {
    @Test
    fun deletingLinkedArticleReturnsToSourceAndKeepsItsLinkLabel() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = MapRepository(context, MapDatabase.open(context))
        val sourceId = UUID.randomUUID().toString()
        val targetId = UUID.randomUUID().toString()
        val sourceTitle = "Source $sourceId"
        val targetTitle = "Target $targetId"
        try {
            repository.saveArticle(sourceId, sourceTitle, """See <a href="article:$targetId">the harbor</a>.""")
            repository.saveArticle(targetId, targetTitle, "")
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var maps: MapsViewModel
                scenario.onActivity { maps = ViewModelProvider(it)[MapsViewModel::class.java] }
                runBlocking {
                    withTimeout(5_000) { maps.state.first { it.ready && !it.busy } }
                }
                scenario.onActivity { maps.openWorld(WORLD_ID) }
                runBlocking {
                    withTimeout(5_000) { maps.state.first { it.worldId == WORLD_ID && !it.busy } }
                }
                scenario.onActivity { activity ->
                    activity.findViewById<View>(R.id.drawerKnowledge).performClick()
                    activity.supportFragmentManager.setFragmentResult(
                        ArticleEditorDialog.RESULT,
                        bundleOf(ArticleEditorDialog.ARTICLE_ID to sourceId),
                    )
                    val body = activity.findViewById<TextView>(R.id.articleBody)
                    val text = body.text as Spanned
                    text.getSpans(0, text.length, ClickableSpan::class.java).single().onClick(body)
                }

                onView(withId(R.id.deleteArticle)).perform(click())
                onView(withId(android.R.id.button2)).perform(click())
                onView(withId(R.id.articleHeading)).check(matches(withText(targetTitle)))
                assertTrue(repository.listArticles().any { it.id == targetId })

                onView(withId(R.id.deleteArticle)).perform(click())
                onView(withId(android.R.id.button1)).perform(click())
                runBlocking {
                    withTimeout(5_000) { maps.state.first { it.articles.none { article -> article.id == targetId } } }
                }

                onView(withId(R.id.articleHeading)).check(matches(withText(sourceTitle)))
                onView(withId(R.id.articleBody)).check(matches(withText("See the harbor.")))
                scenario.onActivity { activity ->
                    val text = activity.findViewById<TextView>(R.id.articleBody).text
                    val spans = (text as? Spanned)?.getSpans(0, text.length, ClickableSpan::class.java).orEmpty()
                    assertEquals(0, spans.size)
                }
                assertFalse(repository.listArticles().any { it.id == targetId })
            }
        } finally {
            repository.deleteArticle(sourceId)
            repository.deleteArticle(targetId)
        }
    }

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
