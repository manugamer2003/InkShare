package com.manuelperez.inkshare
import org.junit.Assert.*
import org.junit.Test
class DeckExportTest {
 private fun card(id:Int, colors:Set<String> = setOf("Amber")) = DeckCard(LorcanaCard(id,"Ariel - Singer",1,"1","1","",true,true,colors),true,true,4,null)
 @Test fun exportCombinesEditionsAndImportsAgain() {
  val cards=mapOf(1 to card(1),2 to card(2))
  val deck=SavedDeck("a","Test",DeckFormat.CORE,mapOf(1 to 2,2 to 2),selectedInks=setOf("Amber"))
  val text=DeckTextExport.export(deck,cards,emptyMap())
  assertTrue(text.contains("4 Ariel - Singer"))
  val result=DeckTextImport.parse(text,deck,cards,"2026-09-29")
  assertTrue(result.errors.isEmpty()); assertEquals(4,result.counts.values.sum())
  assertEquals(deck,DeckCodec.decode("uid",DeckCodec.encode("uid",listOf(deck))).single())
 }
 @Test fun chosenInksRejectOtherInkAndDualInkOutsideSelection() {
  val deck=SavedDeck("a","Test",DeckFormat.CORE,selectedInks=setOf("Amber"))
  for(colors in listOf(setOf("Ruby"),setOf("Amber","Ruby"))) {
   assertThrows(IllegalArgumentException::class.java) { DeckRules.change(deck,1,1,mapOf(1 to card(1,colors)),"2026-09-29") }
  }
 }
}
