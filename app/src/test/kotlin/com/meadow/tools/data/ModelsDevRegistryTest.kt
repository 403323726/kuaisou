package com.meadow.tools.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsDevRegistryTest {
    private val fixture = """
        {
          "deepseek": {
            "id": "deepseek",
            "name": "DeepSeek",
            "api": "https://api.deepseek.com",
            "npm": "@ai-sdk/openai-compatible",
            "doc": "https://api-docs.deepseek.com",
            "env": ["DEEPSEEK_API_KEY"],
            "models": {
              "deepseek-v4-flash": {
                "id": "deepseek-v4-flash",
                "name": "DeepSeek V4 Flash",
                "reasoning": true,
                "structured_output": true,
                "modalities": {"input": ["text", "image"], "output": ["text"]},
                "limit": {"context": 131072}
              },
              "text-embedding-v3": {
                "id": "text-embedding-v3",
                "name": "Embedding",
                "modalities": {"input": ["text"], "output": ["text"]}
              }
            }
          },
          "openai": {
            "id": "openai",
            "name": "OpenAI",
            "npm": "@ai-sdk/openai",
            "models": {
              "gpt-4o": {
                "id": "gpt-4o",
                "name": "GPT-4o",
                "modalities": {"input": ["text"], "output": ["text"]}
              }
            }
          },
          "google": {
            "id": "google",
            "name": "Google",
            "npm": "@ai-sdk/google",
            "models": {"gemini": {"id": "gemini", "name": "Gemini"}}
          }
        }
    """.trimIndent()

    @Test
    fun filtersProvidersByCompatibilityPackage() {
        val providers = ModelsDevRegistry.parseProviders(fixture)
        assertEquals(2, providers.size)
        assertEquals(listOf("DeepSeek", "OpenAI"), providers.map { it.name })
        assertFalse(providers.any { it.id == "google" })
    }

    @Test
    fun parsesBaseUrlFallbackAndChatModels() {
        val providers = ModelsDevRegistry.parseProviders(fixture)
        val openai = providers.first { it.id == "openai" }
        assertEquals("https://api.openai.com/v1", openai.baseUrl)
        val deepseek = providers.first { it.id == "deepseek" }
        assertEquals(listOf("deepseek-v4-flash"), deepseek.models.map { it.id })
        val model = deepseek.models.single()
        assertEquals("DeepSeek V4 Flash", model.name)
        assertTrue(model.reasoning)
        assertTrue(model.structuredOutput)
        assertTrue(model.supportsImage)
        assertEquals(131072, model.contextLimit)
        assertEquals("DEEPSEEK_API_KEY", deepseek.apiKeyEnv)
        assertFalse(openai.models.single().supportsImage)
    }
}
