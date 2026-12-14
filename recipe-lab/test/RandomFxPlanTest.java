package com.bitwig.mods.recipelab;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;

public final class RandomFxPlanTest {
    static int checks;
    static void check(boolean ok,String message) {checks++; if(!ok)throw new AssertionError(message);}
    static void fail(Runnable r) {try{r.run();}catch(IllegalArgumentException e){checks++;return;}throw new AssertionError("Expected refusal");}
    public static void main(String[] args) throws Exception {
        String text=Files.readString(Path.of(args[0]));var recipe=Recipe.parse(text);
        check(recipe.fx()!=null && recipe.recut()==null && recipe.tail()==null,"separate family");
        var a=RandomFxPlan.create(recipe,"seed-42",7.25,71.25);
        check(a.cuts().size()==128,"bounded count");
        check(a.equals(RandomFxPlan.create(recipe,"seed-42",7.25,71.25)),"stable settings and choices");
        check(a.json().equals(RandomFxPlan.create(recipe,"seed-42",7.25,71.25).json()),"stable serialized schedule");
        check(!a.equals(RandomFxPlan.create(recipe,"seed-73",7.25,71.25)),"explicit variation changes schedule");
        var shifted=RandomFxPlan.create(recipe,"seed-42",10,74);
        boolean identical=true,bounds=true;var pool=new HashSet<String>();
        for(int i=0;i<128;i++) {
            var x=a.cuts().get(i);var y=shifted.cuts().get(i);pool.add(x.effect());
            identical &= x.settings().equals(y.settings()) && x.effect().equals(y.effect()) && y.start()-x.start()==2.75;
            for(var e:x.settings().entrySet()) bounds &= Double.isFinite(e.getValue()) && (e.getKey().equals("cutoff_hz")?e.getValue()>=300&&e.getValue()<=8000:e.getValue()>=0&&e.getValue()<=1);
            if(x.effect().equals("flanger")) bounds &= x.settings().get("FEEDBACK")<=.45;
        }
        check(identical,"start position does not change RNG sequence");check(bounds,"finite bounded parameters");check(pool.size()==5,"factory seed exercises whole pool");
        check(RandomFxPlan.create(recipe,"seed-42",0,1.125).cuts().getLast().end()==1.125,"last cut trimmed");
        for(String mode:recipe.outputs()) {
            var plan=RecipePlan.create(recipe,new RecipePlan.Span(4,8),mode,"seed-42");
            check(plan.cutoff().isEmpty() && plan.enabled().isEmpty(),"no filter-family automation plan");
            check(RandomFxPlan.create(recipe,plan.patternId(),plan.start(),plan.end()).equals(RandomFxPlan.create(recipe,"seed-42",4,8)),"same schedule in all modes");
        }
        fail(()->RandomFxPlan.create(recipe,"missing",0,4)); fail(()->RandomFxPlan.create(recipe,"seed-42",0,64.5));
        fail(()->Recipe.parse(text.replace("\"seed\": 42","\"seed\": 0.5")));
        fail(()->Recipe.parse(text.replace("\"seed\": 42","\"seed\": 2147483648")));
        fail(()->Recipe.parse(text.replace("\"grid_beats\": 0.5","\"grid_beats\": 0.3")));
        fail(()->Recipe.parse(text.replace("\"trim\"","\"extend\"")));
        fail(()->Recipe.parse(text.replace("\"flanger\"","\"shell.exec\"")));
        fail(()->Recipe.parse(text.replace("\"seed-73\"","\"seed-42\"")));
        System.out.println("RANDOM_FX_PLAN_TEST_OK checks="+checks);
    }
}
